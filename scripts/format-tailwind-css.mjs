import { readFileSync, writeFileSync } from 'node:fs';

const [file] = process.argv.slice(2);
if (!file) {
  throw new Error('Usage: node scripts/format-tailwind-css.mjs <css-file>');
}

const css = readFileSync(file, 'utf8');
const formatted = css
  .replace(/}\s*/g, '}\n')
  .trimEnd() + '\n';

writeFileSync(file, formatted);
