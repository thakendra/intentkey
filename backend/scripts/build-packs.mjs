// Publishes dictionary language packs: copies each source list into packs/ and writes a manifest
// with size and SHA-256 so the app can show the download size and verify the file.
// Usage: node scripts/build-packs.mjs
import { createHash } from 'node:crypto';
import { copyFileSync, mkdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';

const sources = [
  { language: 'en', version: 2, kind: 'dictionary', source: '../android/app/src/main/assets/dict/en.tsv', license: 'SCOWL (permissive), see SCOWL-Copyright.txt' },
];

mkdirSync('packs', { recursive: true });
const packs = sources.map((s) => {
  const file = `${s.language}-${s.kind}-v${s.version}.tsv`;
  copyFileSync(s.source, `packs/${file}`);
  const data = readFileSync(`packs/${file}`);
  return {
    language: s.language, version: s.version, kind: s.kind, file,
    bytes: statSync(`packs/${file}`).size,
    sha256: createHash('sha256').update(data).digest('hex'),
    license: s.license,
  };
});
writeFileSync('packs/manifest.json', JSON.stringify({ packs }, null, 2) + '\n');
console.log(`wrote ${packs.length} pack(s)`);
