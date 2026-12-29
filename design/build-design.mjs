// Muse Multi — build the FigCraft command script
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { cmds, push } from './fc.mjs';
import { buildCover, buildScreens } from './pages.mjs';
import { buildDesignSystem } from './designsystem.mjs';
import { buildPrototype } from './prototype.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

buildCover();
buildScreens();
buildDesignSystem();
const proto = buildPrototype();
// Leave the Cover as the active page when the file is opened
push('page.select', { id: 1 });

const out = path.join(__dirname, 'scripts', 'muse-multi.commands.json');
fs.mkdirSync(path.dirname(out), { recursive: true });
fs.writeFileSync(out, JSON.stringify(cmds), 'utf8');
console.log('steps:', cmds.length, '| prototype frames:', proto.frames, '->', out);
