package com.chunkporter.legacy7.coremod;

import net.minecraft.launchwrapper.IClassTransformer;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Injects the capture hooks into the 1.7.10 client packet handler. 1.7.10 Forge
 * has no Mixin integration and no packet events, so — per {@code docs/era-1.7.10.md}
 * §7 — this is a plain ASM transformer registered through the
 * {@link ChunkPorterLoadingPlugin} coremod.
 *
 * <p>Hook targets (MCP names; SRG names verified against the 1.7.10
 * {@code notch-srg.srg} of mappings snapshot_20140925 on this machine — see
 * {@code docs/porting-notes.md} §14):</p>
 * <ul>
 *   <li>{@code NetHandlerPlayClient.handleChunkData} / {@code func_147263_a}
 *       {@code (Lnet/minecraft/network/play/server/S21PacketChunkData;)V} →
 *       {@code CaptureHook.onChunkData(Object)} at HEAD;</li>
 *   <li>{@code NetHandlerPlayClient.handleUpdateTileEntity} / {@code func_147273_a}
 *       {@code (Lnet/minecraft/network/play/server/S35PacketUpdateTileEntity;)V} →
 *       {@code CaptureHook.onUpdateTileEntity(Object)} at HEAD.</li>
 * </ul>
 *
 * <p>The injected call passes the packet as {@code Object} and references only the
 * hook class (never a vanilla class or member), so the same injected bytecode works
 * in the MCP-named dev runtime and the SRG-named production runtime. The injected
 * code is read-only with respect to the packet; vanilla behavior is unchanged.</p>
 */
public class ChunkCaptureTransformer implements IClassTransformer {

    private static final String HANDLER_CLASS =
            "net.minecraft.client.network.NetHandlerPlayClient";
    private static final String HOOK_CLASS =
            "com/chunkporter/legacy7/capture/CaptureHook";

    @Override
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null || !HANDLER_CLASS.equals(transformedName)) {
            return bytes;
        }
        try {
            return instrument(bytes);
        } catch (RuntimeException e) {
            // never break the game because of a capture failure: leave the class
            // untouched and let the mod log surface the problem at init
            System.err.println("[ChunkPorter] capture transformer failed on "
                    + transformedName + ": " + e);
            return bytes;
        }
    }

    private byte[] instrument(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(0);
        ClassVisitor visitor = new ClassVisitor(Opcodes.ASM5, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String methodName,
                    String desc, String signature, String[] exceptions) {
                MethodVisitor original = super.visitMethod(access, methodName, desc,
                        signature, exceptions);
                if (isChunkData(methodName, desc)) {
                    return new HeadInjector(original, "onChunkData",
                            "(Ljava/lang/Object;)V");
                }
                if (isUpdateTileEntity(methodName, desc)) {
                    return new HeadInjector(original, "onUpdateTileEntity",
                            "(Ljava/lang/Object;)V");
                }
                return original;
            }
        };
        reader.accept(visitor, 0);
        return writer.toByteArray();
    }

    private static boolean isChunkData(String name, String desc) {
        return desc.equals("(Lnet/minecraft/network/play/server/S21PacketChunkData;)V")
                && (name.equals("handleChunkData") || name.equals("func_147263_a"));
    }

    private static boolean isUpdateTileEntity(String name, String desc) {
        return desc.equals("(Lnet/minecraft/network/play/server/S35PacketUpdateTileEntity;)V")
                && (name.equals("handleUpdateTileEntity") || name.equals("func_147273_a"));
    }

    /** Injects {@code CaptureHook.<hook>(param1)} before the original method body. */
    private static final class HeadInjector extends MethodVisitor {

        private final String hook;
        private final String hookDesc;
        private boolean injected;

        HeadInjector(MethodVisitor original, String hook, String hookDesc) {
            super(Opcodes.ASM5, original);
            this.hook = hook;
            this.hookDesc = hookDesc;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            injected = true;
            // stack: [packet]; the call consumes it again, so the original method
            // starts exactly as before
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK_CLASS, hook, hookDesc, false);
        }

        /** Exposed for inspection: whether the hook was injected. */
        boolean wasInjected() {
            return injected;
        }
    }
}
