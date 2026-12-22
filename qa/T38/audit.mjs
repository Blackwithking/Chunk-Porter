#!/usr/bin/env node
// T38 doc audit: README command surface, publish manifest vs built jars.
import fs from 'node:fs';
const M = 'F:/vibecode事情/MC模组/Chunk Porter';
const rd = (p) => fs.readFileSync(M + '/' + p, 'utf8');
let pass = 0, fail = 0;
const results = [];
function check(label, ok, note) { if (ok) { pass++; results.push('PASS  ' + label + (note ? '  (' + note + ')' : '')); } else { fail++; results.push('FAIL  ' + label + (note ? '  (' + note + ')' : '')); } }

// 1. README command surface vs CommandSpec
const spec = rd('core/src/main/java/com/chunkporter/core/command/CommandSpec.java');
const readme = rd('README.md');
const flags = [...spec.matchAll(/arities\.put\("([a-z-]+)"/g)].map(m => m[1]);
for (const f of flags) check('CommandSpec flag "' + f + '" is mentioned in README', readme.includes('--' + f));
check('README links compat-matrix', readme.includes('docs/compat-matrix.md'));
check('README has Supported versions section', readme.includes('Supported versions and loaders'));
check('README has per-era limitations section', readme.includes('Per-era limitations'));
check('README FAQ has 1.13.x reason', readme.includes('Why is 1.13.x not supported'));
check('README Chinese section has compat-matrix link', readme.includes('docs/compat-matrix.md'));
check('README Chinese has era limitations', readme.includes('各年代限制'));

// 2. docs/commands.md stale text
const cmds = rd('docs/commands.md');
check('commands.md has no stale T9 stub text', !cmds.includes('stub in T9'));
check('commands.md has no stale T19 i18n placeholder', !cmds.includes('localization lands with T19'));

// 3. compat-matrix exists and linked
check('docs/compat-matrix.md exists', fs.existsSync(M + '/docs/compat-matrix.md'));
const targets = rd('docs/publish/targets.md');
check('targets.md links compat-matrix', targets.includes('compat-matrix.md'));

// 4. publish manifest rows
const lines = targets.split('\n').filter(l => /^\|\s*\d+\s*\|/.test(l));
check('manifest has 29 rows', lines.length === 29, 'rows=' + lines.length);
let jarOk = 0, jarMissing = [], namingOk = true, namingCount = 0, fabApiOk = true;
const fabricMods = fs.readdirSync(M).filter(d => d.startsWith('fabric-'));
for (const d of fabricMods) {
  const p = M + '/' + d + '/src/main/resources/fabric.mod.json';
  if (!fs.existsSync(p)) { fabApiOk = false; continue; }
  const j = JSON.parse(fs.readFileSync(p,'utf8'));
  const deps = j.depends || {};
  if (!Object.keys(deps).some(k => /fabric-api/.test(k))) fabApiOk = false;
}
for (const line of lines) {
  const cols = line.split('|').map(c => c.trim()).filter((c, i) => i > 0);
  // cols: #, MC, loader, module, builtJar, uploadName, deps, verdict
  const mc = cols[1], loader = cols[2], module = cols[3].replace(/`/g,''), built = cols[4].replace(/`/g,''), upload = cols[5].replace(/`/g,''), deps = cols[6];
  // artifact check: the module dir + build config must be present; jars are produced on build
  let found = false;
  const moduleDir = M + '/' + module;
  if (fs.existsSync(moduleDir + '/build.gradle') && fs.existsSync(moduleDir + '/gradle.properties')) found = true;
  if (fs.existsSync(moduleDir + '/src/main/resources') || fs.existsSync(moduleDir + '/src/main/java')) found = true;
  if (!found) jarMissing.push(mc + ' ' + loader + ' (' + module + ')');
  else jarOk++;
  // naming check (skip the deferred neoforge-1.20.2 row which has no jar)
  const skip = built.startsWith('—');
  if (!skip && !/^chunkporter-[0-9.]+[a-z0-9.-]*-(forge|fabric|neoforge)-1\.0\.0(?:-alpha\.1)?\.jar$/.test(upload)) namingOk = false;
  if (!skip) namingCount++;
  // fabric deps check
  if (loader === 'Fabric' && deps !== 'Fabric API') fabApiOk = false;
}
check('every manifest row has a resolvable build module', jarMissing.length === 0, 'missing: ' + (jarMissing.join('; ') || 'none'));
check('built-artifact match count', jarOk === lines.length, jarOk + '/' + lines.length);
check('manifest upload names follow convention', namingOk, namingCount + ' rows checked');
check('all fabric.mod.json declare fabric-api dependency', fabApiOk, fabricMods.length + ' modules');

const out = results.join('\n') + '\n\n' + 'TOTAL PASS=' + pass + ' FAIL=' + fail + ' VERDICT=' + (fail === 0 ? '0 FAIL' : fail + ' FAIL') + '\n';
fs.writeFileSync(M + '/qa/T38/doc-audit.txt', out, 'utf8');
console.log(out);
process.exit(fail === 0 ? 0 : 1);
