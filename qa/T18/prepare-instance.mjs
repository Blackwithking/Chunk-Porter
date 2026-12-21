import fs from "node:fs";
import path from "node:path";
import {spawnSync} from "node:child_process";
const src="F:/vibecode事情/农场物语私活/.minecraft";
const name="FarmingTales_ForgeⅡ v1.5.2fix2";
const original=path.join(src,"versions",name);
const dest="F:/t18-farmtales";
fs.mkdirSync(dest,{recursive:true});
const json=JSON.parse(fs.readFileSync(path.join(original,`${name}.json`),"utf8"));
const vanilla=JSON.parse(fs.readFileSync(path.join("C:/Users/18508/AppData/Roaming/.minecraft/versions/1.20.1/1.20.1.json"),"utf8"));
function allowed(a){if(typeof a==="string")return [a]; const r=a.rules[0];if(r.features)return [];if(r.os&&r.os.name&&r.os.name!=="windows")return [];if(r.os&&r.os.arch)return [];return r.action==="allow"?(Array.isArray(a.value)?a.value:[a.value]):[];}
const libs=[...vanilla.libraries,...json.libraries];
const libdir=path.join(src,"libraries");
const asciiLib=path.join(dest,"runtime-libraries");
const nativePath=path.join(original,`${name}-natives`);
for (const l of libs) {
  const p=l.downloads?.artifact?.path;
  if(!p||!fs.existsSync(path.join(libdir,p))||/natives-linux|natives-macos|natives-windows-arm64|natives-windows-x86/.test(p))continue;
  const out=path.join(asciiLib,p);
  fs.mkdirSync(path.dirname(out),{recursive:true});
  if(!fs.existsSync(out))fs.linkSync(path.join(libdir,p),out);
}
for(const a of [...json.arguments.jvm,...vanilla.arguments.jvm].flatMap(allowed)) {
  if(!Array.isArray(a.value))continue;
  for(const token of a.value) {
    if(!token.startsWith(libdir)||!token.endsWith(".jar"))continue;
    const rel=path.relative(libdir,token),out=path.join(asciiLib,rel);
    fs.mkdirSync(path.dirname(out),{recursive:true});
    if(!fs.existsSync(out))fs.linkSync(token,out);
  }
}
const libraryRoot=asciiLib;
// Mirror the whole source libraries tree: the version JSON has no downloads entry for
// several maven-only jars (fmlcore, javafmllanguage, mclanguage, the SRG client, the
// forge client/universal jars). FML locates them from -DlibraryDirectory, so they must
// exist under the ASCII copy.
{
  const p=spawnSync("robocopy.exe",[libdir,asciiLib,"/E","/COPY:DAT","/R:1","/W:1","/NP","/NFL","/NDL"],{stdio:"inherit"});
  if(p.status>=8) throw new Error(`robocopy libraries failed ${p.status}`);
}
const cp=[...new Set(libs.filter(l=>l.downloads?.artifact).map(l=>l.downloads.artifact.path).filter(p=>!/(natives-linux|natives-macos|natives-windows-arm64|natives-windows-x86)\.jar$/.test(p)).map(p=>path.join(libraryRoot,p)).filter(p=>fs.existsSync(p)).concat(path.join(original,`${name}.jar`)))];
function cpTree(relative){const out=path.join(dest,relative);fs.mkdirSync(path.dirname(out),{recursive:true});const args=[path.join(original,relative),out,"/E","/COPY:DAT","/R:1","/W:1","/NP"];const p=spawnSync("robocopy.exe",args,{stdio:"inherit"});if(p.status>=8)throw new Error(`robocopy ${relative} failed ${p.status}`);}
for(const p of ["mods","config","kubejs","defaultconfigs","tlm_custom_pack","saves/test1"])cpTree(p);
for(const p of ["options.txt","rhino.local.properties"])fs.copyFileSync(path.join(original,p),path.join(dest,p));
fs.copyFileSync(path.join(original,`${name}.json`),path.join(dest,"farmtales-original.json"));
const natives=path.join(original,`${name}-natives`);
const replacements={"${library_directory}":asciiLib,"${classpath_separator}":";","${version_name}":name,"${natives_directory}":natives,"${classpath}":cp.join(";"),"${asset_index_name}":json.assetIndex.id};
function subst(s){return s.replace(/\$\{[a-z_]+\}/g,m=>replacements[m]??m);}
const jvm=[...json.arguments.jvm,...vanilla.arguments.jvm].flatMap(allowed).map(v=>subst(v).replaceAll(libdir,asciiLib));
const sub={"${auth_player_name}":"ChunkTester","${version_name}":name,"${game_directory}":dest,"${assets_root}":path.join(src,"assets"),"${asset_index_name}":json.assetIndex.id,"${assets_index_name}":json.assetIndex.id,"${auth_uuid}":"58aa2722-4c45-4e3f-8abc-ebffa2c68750","${auth_access_token}":"0","${clientid}":"","${auth_xuid}":"","${user_type}":"legacy","${version_type}":"PCL","${resolution_width}":"1280","${resolution_height}":"720"};
const game=[...json.arguments.game].flatMap(allowed).map(v=>subst(v).replace(/\$\{[a-z_]+\}/g,m=>sub[m]??m).replaceAll(libdir,asciiLib)).concat(["--quickPlaySingleplayer","test1"]);
const quote=s=>`"${s.replaceAll('"','""')}"`;
const bat=["@echo off","chcp 65001>nul",`cd /d ${quote(dest)}`,`"C:\\Program Files\\Java\\jdk-17\\bin\\java.exe" -Dfile.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dchunkporter.qa.script=%QA_SCRIPT% -Dchunkporter.qa.out=%QA_OUT% -Xmx8G -Xmn1G ${jvm.map(quote).join(" ")} ${quote("cpw.mods.bootstraplauncher.BootstrapLauncher")} ${game.map(quote).join(" ")}`].join("\r\n")+"\r\n";
fs.mkdirSync(path.join(dest,"logs"),{recursive:true});
fs.mkdirSync(path.join(dest,"crash-reports"),{recursive:true});
fs.writeFileSync(path.join(dest,"run-t18.bat"),bat);
const originalMods=fs.readdirSync(path.join(original,"mods")).filter(n=>n.endsWith(".jar")).sort();
const copied=fs.readdirSync(path.join(dest,"mods")).filter(n=>n.endsWith(".jar")).sort();
const bad=originalMods.filter(n=>!copied.includes(n)||fs.statSync(path.join(original,"mods",n)).size!==fs.statSync(path.join(dest,"mods",n)).size);
if(bad.length)throw new Error(`Incomplete mods: ${bad}`);
console.log(JSON.stringify({dest,originalMods:originalMods.length,copied:copied.length,forge:game[game.indexOf("--fml.forgeVersion")+1],jar:original+`/${name}.jar`,classpath:cp.length,source:original,playerUuid:sub["${auth_uuid}"]},null,2));
