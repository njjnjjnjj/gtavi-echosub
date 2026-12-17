# EchoSub TV 产品宣传视频制作目录

本目录包含 **EchoSub TV · GTA VI 电视端离线字幕** 产品宣传视频（1080p Full HD · 30fps · 45 秒 · 原创 Synthwave 配乐）的全部源代码与渲染产物。

## 目录结构

- `promo.html`：基于 HTML5 Canvas + SVG + CSS3 的确定性帧动画场景（直接复用 `app/src/tv/assets/` 中的 Noto Sans SC 字体、官方 EchoSub 矢量 Logo 路径与 22 个 GTA VI 电台方形台标）。
- `make_audio.py`：基于 NumPy 合成的 48kHz 立体声 Vice City Synthwave 原创配乐与场景转场/UI 提示音效，输出 `soundtrack.wav`。
- `render_video.mjs`：基于 Node.js 原生 WebSocket + Chrome DevTools Protocol (CDP) 的零依赖逐帧渲染器，通过 FFmpeg 封装 H.264 + AAC 成品视频。
- `EchoSub-TV-Promo.mp4`：最终渲染成品（1920×1080，30fps，45s）。

## 重新生成视频

环境依赖：Python 3（含 `numpy`）、Node.js 22+、Chrome/Edge、`ffmpeg`。

```powershell
# 1. 生成原创 Synthwave 配乐 (promo/soundtrack.wav)
python promo\make_audio.py

# 2. 仅渲染 9 张关键帧静态预览（快速检查画面排版）
node promo\render_video.mjs --preview

# 3. 完整渲染 1080p 30fps 宣传视频 (promo/EchoSub-TV-Promo.mp4)
node promo\render_video.mjs
```
