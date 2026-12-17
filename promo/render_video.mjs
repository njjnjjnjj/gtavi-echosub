import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { spawn } from "node:child_process";

const PROMO_DIR = import.meta.dirname;
const REPO_ROOT = path.resolve(PROMO_DIR, "..");
const TV_ASSETS_DIR = path.join(REPO_ROOT, "app", "src", "tv", "assets");
const OUT_MP4 = path.join(PROMO_DIR, "EchoSub-TV-Promo.mp4");
const AUDIO_WAV = path.join(PROMO_DIR, "soundtrack.wav");
const CHROME_PROFILE_DIR = path.join(PROMO_DIR, ".chrome_profile");

const CHROME_CANDIDATES = [
  process.env.CHROME_PATH,
  "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
  "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
  "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe"
].filter(Boolean);

const CHROME_PATH = CHROME_CANDIDATES.find(p => fs.existsSync(p));
if (!CHROME_PATH) {
  throw new Error("Could not find Chrome or Edge executable. Set CHROME_PATH env var.");
}

const FPS = 30;
const DURATION_S = 45.0;
const TOTAL_FRAMES = Math.round(FPS * DURATION_S); // 1350 frames
const IS_PREVIEW = process.argv.includes("--preview");

const MIME = {
  ".html": "text/html; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".ttf": "font/ttf",
  ".webp": "image/webp",
  ".png": "image/png",
  ".svg": "image/svg+xml"
};

function startStaticServer() {
  return new Promise((resolve) => {
    const server = http.createServer((req, res) => {
      const urlPath = (req.url || "/").split("?")[0];
      let filePath;
      if (urlPath === "/" || urlPath === "/promo.html") {
        filePath = path.join(PROMO_DIR, "promo.html");
      } else if (urlPath.startsWith("/assets/")) {
        filePath = path.join(TV_ASSETS_DIR, urlPath.slice("/assets/".length));
      } else {
        res.writeHead(404);
        res.end("Not found");
        return;
      }
      fs.readFile(filePath, (err, data) => {
        if (err) {
          res.writeHead(404);
          res.end("File error");
          return;
        }
        const ext = path.extname(filePath).toLowerCase();
        res.writeHead(200, {
          "Content-Type": MIME[ext] || "application/octet-stream",
          "Cache-Control": "public, max-age=3600"
        });
        res.end(data);
      });
    });
    server.listen(0, "127.0.0.1", () => {
      resolve({ server, port: server.address().port });
    });
  });
}

class CdpClient {
  constructor(wsUrl) {
    this.wsUrl = wsUrl;
    this.nextId = 1;
    this.pending = new Map();
  }

  async connect() {
    this.ws = new WebSocket(this.wsUrl);
    await new Promise((resolve, reject) => {
      this.ws.addEventListener("open", resolve, { once: true });
      this.ws.addEventListener("error", reject, { once: true });
    });
    this.ws.addEventListener("message", (ev) => {
      const msg = JSON.parse(ev.data.toString());
      if (msg.id && this.pending.has(msg.id)) {
        const { resolve, reject } = this.pending.get(msg.id);
        this.pending.delete(msg.id);
        if (msg.error) reject(new Error(msg.error.message));
        else resolve(msg.result);
      }
    });
  }

  send(method, params = {}) {
    const id = this.nextId++;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      this.ws.send(JSON.stringify({ id, method, params }));
    });
  }

  close() {
    try { this.ws.close(); } catch {}
  }
}

async function launchChrome(port) {
  fs.mkdirSync(CHROME_PROFILE_DIR, { recursive: true });

  const chrome = spawn(CHROME_PATH, [
    "--headless=new",
    "--disable-gpu-sandbox",
    "--no-sandbox",
    "--hide-scrollbars",
    "--mute-audio",
    "--autoplay-policy=no-user-gesture-required",
    "--window-size=1920,1080",
    "--force-device-scale-factor=1",
    `--user-data-dir=${CHROME_PROFILE_DIR}`,
    "--remote-debugging-port=0",
    `http://127.0.0.1:${port}/promo.html`
  ], { stdio: ["ignore", "pipe", "pipe"] });

  const debugPort = await new Promise((resolve, reject) => {
    let buf = "";
    const timer = setTimeout(() => reject(new Error("Chrome startup timeout")), 15000);
    chrome.stderr.on("data", (chunk) => {
      buf += chunk.toString();
      const m = buf.match(/DevTools listening on ws:\/\/127\.0\.0\.1:(\d+)\//);
      if (m) {
        clearTimeout(timer);
        resolve(Number(m[1]));
      }
    });
    chrome.on("exit", (code) => {
      clearTimeout(timer);
      reject(new Error(`Chrome exited early (${code}): ${buf}`));
    });
  });

  const targets = await fetch(`http://127.0.0.1:${debugPort}/json/list`).then(r => r.json());
  const page = targets.find(t => t.type === "page");
  if (!page) throw new Error("No page target found");

  const cdp = new CdpClient(page.webSocketDebuggerUrl);
  await cdp.connect();
  await cdp.send("Page.enable");
  await cdp.send("Runtime.enable");
  await cdp.send("Emulation.setDeviceMetricsOverride", {
    width: 1920,
    height: 1080,
    deviceScaleFactor: 1,
    mobile: false
  });

  await cdp.send("Runtime.evaluate", {
    awaitPromise: true,
    expression: `(async () => {
      while (document.readyState !== 'complete') {
        await new Promise(r => setTimeout(r, 30));
      }
      await document.fonts.ready;
      const imgs = Array.from(document.images);
      await Promise.all(imgs.map(img => img.complete ? img.decode().catch(() => {}) : new Promise(res => {
        img.onload = () => img.decode().catch(() => {}).finally(res);
        img.onerror = res;
      })));
      return { fonts: document.fonts.size, images: imgs.length };
    })()`
  });

  return { chrome, cdp };
}

async function captureFrame(cdp, t, format = "jpeg") {
  await cdp.send("Runtime.evaluate", {
    awaitPromise: true,
    expression: `new Promise(r => { window.renderAt(${t.toFixed(4)}); requestAnimationFrame(() => r(true)); })`
  });
  const params = format === "png"
    ? { format: "png", fromSurface: true }
    : { format: "jpeg", quality: 96, fromSurface: true };
  const { data } = await cdp.send("Page.captureScreenshot", params);
  return Buffer.from(data, "base64");
}

async function main() {
  const { server, port } = await startStaticServer();
  let chrome;
  let cdp;
  try {
    ({ chrome, cdp } = await launchChrome(port));

    if (IS_PREVIEW) {
      const previewDir = path.join(PROMO_DIR, "previews");
      fs.mkdirSync(previewDir, { recursive: true });
      const checkpoints = [
        [1.2, "01_hook.png"],
        [4.5, "02_logo_reveal.png"],
        [10.5, "03_engine_stats.png"],
        [16.2, "04_hud_flash_fm.png"],
        [20.2, "05_hud_music_pursuit.png"],
        [23.2, "06_hud_wktt.png"],
        [28.5, "07_stations_wall.png"],
        [36.0, "08_tv_and_companion.png"],
        [42.2, "09_outro.png"]
      ];
      for (const [t, name] of checkpoints) {
        const buf = await captureFrame(cdp, t, "png");
        fs.writeFileSync(path.join(previewDir, name), buf);
        console.log(`Captured ${name} @ t=${t}s`);
      }
      return;
    }

    if (!fs.existsSync(AUDIO_WAV)) {
      throw new Error(`Missing ${AUDIO_WAV}. Run make_audio.py first.`);
    }

    const ff = spawn("ffmpeg", [
      "-y",
      "-f", "image2pipe",
      "-vcodec", "mjpeg",
      "-framerate", String(FPS),
      "-i", "pipe:0",
      "-i", AUDIO_WAV,
      "-c:v", "libx264",
      "-profile:v", "high",
      "-level:v", "4.2",
      "-crf", "16",
      "-preset", "medium",
      "-pix_fmt", "yuv420p",
      "-c:a", "aac",
      "-b:a", "256k",
      "-ar", "48000",
      "-movflags", "+faststart",
      "-shortest",
      OUT_MP4
    ], { stdio: ["pipe", "pipe", "pipe"] });

    let ffErr = "";
    ff.stderr.on("data", (d) => { ffErr += d.toString(); });
    const ffDone = new Promise((resolve, reject) => {
      ff.on("close", (code) => code === 0 ? resolve() : reject(new Error(`ffmpeg exited ${code}:\n${ffErr.slice(-1200)}`)));
    });

    const t0 = Date.now();
    for (let f = 0; f < TOTAL_FRAMES; f++) {
      const t = f / FPS;
      const jpg = await captureFrame(cdp, t, "jpeg");
      if (!ff.stdin.write(jpg)) {
        await new Promise(r => ff.stdin.once("drain", r));
      }
      if ((f + 1) % 150 === 0 || f === TOTAL_FRAMES - 1) {
        const elapsed = ((Date.now() - t0) / 1000).toFixed(1);
        console.log(`Rendered ${f + 1}/${TOTAL_FRAMES} frames (${((f + 1) / TOTAL_FRAMES * 100).toFixed(0)}%) in ${elapsed}s`);
      }
    }
    ff.stdin.end();
    await ffDone;
    const sizeMb = (fs.statSync(OUT_MP4).size / (1024 * 1024)).toFixed(2);
    console.log(`SUCCESS: ${OUT_MP4} (${sizeMb} MB)`);
  } finally {
    if (cdp) cdp.close();
    if (chrome) {
      try { chrome.kill(); } catch {}
    }
    server.close();
    // Clean up temporary Chrome profile directory after render
    setTimeout(() => {
      try { fs.rmSync(CHROME_PROFILE_DIR, { recursive: true, force: true }); } catch {}
    }, 300);
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
