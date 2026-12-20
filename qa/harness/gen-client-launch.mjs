// Generates client-launch.bat for the production Forge 1.20.1 client, mirroring
// the command line the MCP launcher used (see mcp_launcher/game/logs/latest.log:
// gameDir C:\Users\18508\.minecraft, SRG client from libraries, BootstrapLauncher).
// Usage: node gen-client-launch.mjs <out.bat> <qa.script> <qa.out> [quickPlay host:port]
// Run the .bat with cwd = mcp_launcher/game so logs land in game/logs/latest.log.
import fs from "fs";

const A = "C:/Users/18508/AppData/Roaming/.minecraft"; // library root + assets
const GAME_DIR = "C:/Users/18508/.minecraft";
const VERSION = "1.20.1-forge-47.4.28";
const NATIVES = `${A}/versions/${VERSION}/natives`;

const forge = JSON.parse(fs.readFileSync(`${A}/versions/${VERSION}/${VERSION}.json`, "utf8"));
const vanilla = JSON.parse(fs.readFileSync(`${A}/versions/1.20.1/1.20.1.json`, "utf8"));

const subs = {
  "${library_directory}": `${A}/libraries`,
  "${classpath_separator}": ";",
  "${version_name}": VERSION,
  "${natives_directory}": NATIVES,
};

function subst(s) { return s.replace(/\$\{[a-z_]+\}/g, m => subs[m] ?? m); }

function evalArg(a) {
  if (typeof a === "string") return [a];
  // only single-rule entries exist in these jsons; feature rules (demo, custom
  // resolution, quick plays) are never active here -> drop; os rules: keep windows, drop osx/x86
  const r = a.rules[0];
  if (r.features) return [];
  if (r.os && r.os.name && r.os.name !== "windows") return [];
  if (r.os && r.os.arch) return [];
  return r.action === "allow" ? (Array.isArray(a.value) ? a.value : [a.value]) : [];
}

// classpath: all existing artifact jars from both jsons (windows natives included)
const cp = [];
for (const lib of [...vanilla.libraries, ...forge.libraries]) {
  if (!lib.downloads || !lib.downloads.artifact) continue;
  const p = `${A}/libraries/${lib.downloads.artifact.path}`;
  if (fs.existsSync(p)) cp.push(p);
}
// exclude non-windows natives jars
const cpFiltered = cp.filter(p => !/(natives-linux|natives-macos|natives-windows-arm64|natives-windows-x86)\.jar$/.test(p));

// forge json jvm args (module path etc.), already includes -p list
const jvm = [];
for (const a of forge.arguments.jvm) for (const v of evalArg(a)) jvm.push(subst(v));
// vanilla jvm args: natives dirs + -cp (skip launcher brand/version, heapdump)
for (const a of vanilla.arguments.jvm) for (const v of evalArg(a)) {
  if (v.startsWith("-Dminecraft.launcher.") || v.startsWith("-XX:HeapDumpPath")) continue;
  if (v === "-cp") { jvm.push("-cp", cpFiltered.join(";")); continue; }
  if (v.startsWith("${classpath}")) continue;
  jvm.push(subst(v));
}

// game args
const game = [];
for (const a of vanilla.arguments.game) for (const v of evalArg(a)) game.push(v);
for (const a of forge.arguments.game) for (const v of evalArg(a)) game.push(v);
const gsubs = {
  "${auth_player_name}": "ChunkTester",
  "${version_name}": VERSION,
  "${game_directory}": GAME_DIR,
  "${assets_root}": `${A}/assets`,
  "${assets_index_name}": "5",
  "${auth_uuid}": "4d0fe56c-4d0f-a56c-fcf7-31f833ded6b2",
  "${auth_access_token}": "0",
  "${clientid}": "",
  "${auth_xuid}": "",
  "${user_type}": "legacy",
  "${version_type}": "release",
};
const gameResolved = game.map(v => (typeof v === "string" && v.startsWith("${")) ? (gsubs[v] ?? "") : v);


const [out, qaScript, qaOut, quickPlay] = process.argv.slice(2);
const jvmExtra = [`-Xmx2G`, `-Dchunkporter.qa.script=${qaScript.replace(/\//g, "\\")}`, `-Dchunkporter.qa.out=${qaOut.replace(/\//g, "\\")}`];
const finalGame = quickPlay ? [...gameResolved, "--quickPlayMultiplayer", quickPlay] : gameResolved;

const java = `"C:\\Program Files\\Java\\jdk-17\\bin\\java.exe"`;
const bat = [
  "@echo off",
  `${java} ${jvmExtra.join(" ")} ${jvm.join(" ")} -cp "${cpFiltered.join(";")}" cpw.mods.bootstraplauncher.BootstrapLauncher ${finalGame.join(" ")}`,
].join("\r\n") + "\r\n";
fs.writeFileSync(out, bat);
console.log("wrote", out, "| classpath jars:", cpFiltered.length, "| quickPlay:", quickPlay || "none");
