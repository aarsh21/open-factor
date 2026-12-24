// Renders docs/media/open-factor.mp4 with its poster, and the picture shown when the site is shared, from index.html, frame by frame.
//   node promo/film/render.mjs            the whole film (about two minutes)
//   node promo/film/render.mjs 4.5 13.4   only these seconds, as stills beside this file's frames
// Needs ffmpeg, python3 with numpy, Chromium (CHROME=/path/to/chrome) and playwright-core.
import { createServer } from "node:http";
import { execFileSync, spawn } from "node:child_process";
import { createReadStream, existsSync, mkdirSync, readdirSync, rmSync } from "node:fs";
import { availableParallelism, tmpdir } from "node:os";
import { extname, join, normalize } from "node:path";
import { fileURLToPath } from "node:url";
import { createRequire } from "node:module";

const here = fileURLToPath(new URL(".", import.meta.url)), root = join(here, "../..");
const { chromium } = createRequire(process.env.PLAYWRIGHT ?? import.meta.url)("playwright-core");
const work = process.env.WORK ?? join(tmpdir(), "open-factor-film"), FPS = 60;
const run = (tool, ...args) => execFileSync(tool, args, { stdio: ["ignore", "ignore", "inherit"] });

for (const take of readdirSync(join(here, "takes"))) {
  const to = join(work, "frames", take.replace(".mp4", ""));
  if (existsSync(to)) continue;
  mkdirSync(to, { recursive: true });
  run("ffmpeg", "-v", "error", "-i", join(here, "takes", take), "-vf", "scale=in_color_matrix=bt709:out_color_matrix=bt601:in_range=tv:out_range=pc,format=yuvj444p", "-q:v", "2", join(to, "%04d.jpg"));
}
const types = { ".html": "text/html", ".jpg": "image/jpeg", ".webp": "image/webp", ".woff2": "font/woff2" };
const server = createServer((request, response) => {
  const path = normalize(decodeURIComponent(request.url));
  const file = path.startsWith("/frames/") ? join(work, path) : join(root, path);
  if (!existsSync(file)) return response.writeHead(404).end();
  response.writeHead(200, { "content-type": types[extname(file)] ?? "application/octet-stream", "cache-control": "max-age=600" });
  createReadStream(file).pipe(response);
}).listen(0, "127.0.0.1");
await new Promise(done => server.once("listening", done));

const browser = await chromium.launch({ executablePath: process.env.CHROME, args: ["--no-sandbox"] });
const stage = async () => {
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.on("pageerror", error => { throw error; });
  await page.goto(`http://127.0.0.1:${server.address().port}/promo/film/index.html`);
  await page.evaluate(() => window.ready);
  return page;
};
const draw = async (page, t, path) => {
  await page.evaluate(t => window.seek(t), t);
  await page.screenshot({ path, type: "jpeg", quality: 97 });
};

const stills = process.argv.slice(2).map(Number);
if (stills.length) {
  const page = await stage();
  mkdirSync(join(work, "stills"), { recursive: true });
  for (const t of stills) await draw(page, t, join(work, "stills", `${t.toFixed(2).padStart(5, "0")}.jpg`));
} else {
  const shots = join(work, "shots"), length = await (await stage()).evaluate(() => window.LENGTH), total = Math.round(length * FPS);
  rmSync(shots, { recursive: true, force: true }); mkdirSync(shots, { recursive: true });
  let next = 0;
  await Promise.all(Array.from({ length: Math.max(1, Math.min(8, availableParallelism() - 4)) }, async () => {
    const page = await stage();
    while (next < total) { const n = next++; await draw(page, n / FPS, join(shots, `${String(n).padStart(5, "0")}.jpg`)); }
  }));
  run("python3", join(here, "sound.py"), join(work, "sound.wav"), String(length));
  const film = join(root, "docs/media/open-factor.mp4"), shot = t => join(shots, `${String(Math.round(t * FPS)).padStart(5, "0")}.jpg`), cover = shot(2.4);
  run("ffmpeg", "-v", "error", "-y", "-i", cover, "-q:v", "3", join(root, "docs/media/open-factor-poster.jpg"));
  run("ffmpeg", "-v", "error", "-y", "-i", shot(25.5), "-q:v", "3", join(root, "site/media/film.jpg")); // the page already opens on the cover
  run("ffmpeg", "-v", "error", "-y", "-i", cover, "-vf", "scale=1200:-1,crop=1200:630:0:0", "-q:v", "3", join(root, "site/media/share.jpg"));
  run("ffmpeg", "-v", "error", "-y", "-framerate", String(FPS), "-i", join(shots, "%05d.jpg"), "-i", join(work, "sound.wav"),
    "-vf", "scale=in_range=pc:out_range=tv:in_color_matrix=bt601:out_color_matrix=bt709", "-c:v", "libx264", "-preset", "slow", "-crf", "19", "-tune", "animation", "-pix_fmt", "yuv420p",
    "-color_primaries", "bt709", "-color_trc", "bt709", "-colorspace", "bt709", "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart", "-shortest", film);
}
await browser.close(); server.close();
console.log(stills.length ? `Stills are in ${join(work, "stills")}` : "Rendered docs/media/open-factor.mp4");
