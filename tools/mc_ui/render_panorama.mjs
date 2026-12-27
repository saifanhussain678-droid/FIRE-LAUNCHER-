// Usage (needs puppeteer-core + @sparticuz/chromium): node render_panorama.mjs <faceSize> <day|sunset> <outDir>
// Then flip each face_N.png vertically and save as docs/assets/panorama/<preset>/panorama_N.jpg
import chromium from '@sparticuz/chromium';
import puppeteer from 'puppeteer-core';
import fs from 'fs';
const [,, size, preset, outdir] = process.argv;
const b = await puppeteer.launch({executablePath: await chromium.executablePath(), args:[...chromium.args,'--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader','--allow-file-access-from-files'], headless:true, protocolTimeout: 1800000});
const pg = await b.newPage();
pg.on('console', m => { if (!/deprecated/.test(m.text())) console.log('page:', m.text()); }); pg.on('pageerror', e => console.log('ERR', e.message));
await pg.goto('file:///home/user/FIRE-LAUNCHER-/tools/mc_ui/panorama_render.html');
const t = Date.now();
const r = await pg.evaluate((s, p) => window.renderPanorama({size:+s, preset:p}), size, preset);
fs.mkdirSync(outdir, {recursive:true});
r.faces.forEach((d,i) => fs.writeFileSync(`${outdir}/face_${i}.png`, Buffer.from(d.split(',')[1], 'base64')));
fs.writeFileSync(`${outdir}/ref.png`, Buffer.from(r.ref.split(',')[1], 'base64'));
console.log(JSON.stringify(r.info), r.eye, (Date.now()-t)/1000+'s');
await b.close();
