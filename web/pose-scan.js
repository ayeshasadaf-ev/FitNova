/*
 * FitNova on-device body measurement.
 *
 * Uses Google MediaPipe Pose (a pretrained neural network, bundled in /vendor/mediapipe/pose so it works
 * offline) to find 33 body landmarks and a body silhouette mask in the photo. Everything runs in the browser:
 * the photo is never uploaded. Only the final numbers (cm) go to the server.
 *
 * How the numbers are made:
 *   1. Scale: the user's real height divided by their height in pixels (head-top to soles) = cm per pixel.
 *   2. Levels: bust / waist / hip rows are placed from the shoulder and hip landmarks.
 *   3. Widths: the silhouette width at each row, in pixels x scale = cm.
 *   4. Depth: from an optional side photo; otherwise estimated from the width (CAL.depthToWidth).
 *   5. Circumference: ellipse formula from width and depth.
 *
 * The constants in CAL are anthropometric estimates, NOT fitted to measured data. Calibrate them against
 * real tape measurements before relying on exact values.
 */
(function () {
  const BASE = '/vendor/mediapipe/pose/';
  const CAL = {
    eyeHeightFraction: 0.936,                       // eye height / standing height
    levels: { bust: 0.30, waist: 0.68, hips: 1.05 },// distance below the shoulder line, as a fraction of shoulder-to-hip length
    bandOfShoulder: { bust: [0.70, 1.05], waist: [0.55, 1.0], hips: [0.75, 1.25] }, // plausible torso width / shoulder width
    depthToWidth: { Women: { bust: 0.82, waist: 0.80, hips: 0.76 }, Men: { bust: 0.80, waist: 0.78, hips: 0.74 } },
    buildDepth: { slim: 0.94, average: 1, broad: 1.08 },
    depthBand: [0.55, 1.10],                        // side depth / front width accepted from a side photo
    maxPhotoHeight: 960
  };
  const KEY = [2, 5, 11, 12, 23, 24, 29, 30, 31, 32]; // eyes, shoulders, hips, heels, toes
  const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
  const median = a => { const s = [...a].sort((x, y) => x - y); return s.length ? s[Math.floor(s.length / 2)] : null; };

  let posePromise = null, resolver = null;
  function loadScript(src) {
    return new Promise((ok, fail) => {
      const s = document.createElement('script'); s.src = src; s.onload = ok;
      s.onerror = () => fail(new Error('Could not load the body-detection model.')); document.head.appendChild(s);
    });
  }
  function getPose() {
    if (posePromise) return posePromise;
    posePromise = (async () => {
      if (!window.Pose) await loadScript(BASE + 'pose.js');
      const p = new window.Pose({ locateFile: f => BASE + f });
      p.setOptions({ modelComplexity: 1, smoothLandmarks: false, enableSegmentation: true, smoothSegmentation: false, minDetectionConfidence: 0.5, minTrackingConfidence: 0.5 });
      p.onResults(r => { if (resolver) { const f = resolver; resolver = null; f(r); } });
      await p.initialize();
      return p;
    })().catch(e => { posePromise = null; throw e; });
    return posePromise;
  }
  function detect(pose, canvas) {
    return new Promise(async (ok, fail) => {
      resolver = ok;
      try { await pose.send({ image: canvas }); } catch (e) { resolver = null; fail(e); }
    });
  }

  async function toCanvas(file) {
    let bmp;
    try { bmp = await createImageBitmap(file, { imageOrientation: 'from-image' }); }
    catch (e) {
      bmp = await new Promise((ok, fail) => { const u = URL.createObjectURL(file), i = new Image(); i.onload = () => { URL.revokeObjectURL(u); ok(i); }; i.onerror = () => fail(new Error('That file could not be read as an image.')); i.src = u; });
    }
    const w0 = bmp.width, h0 = bmp.height, k = Math.min(1, CAL.maxPhotoHeight / h0);
    const cv = document.createElement('canvas'); cv.width = Math.round(w0 * k); cv.height = Math.round(h0 * k);
    cv.getContext('2d').drawImage(bmp, 0, 0, cv.width, cv.height);
    if (bmp.close) bmp.close();
    return cv;
  }

  /** Silhouette mask as a flat 0/1 array. The mask arrives as an image; read alpha when it varies, otherwise red. */
  function readMask(maskImg, W, H) {
    const cv = document.createElement('canvas'); cv.width = W; cv.height = H;
    const ctx = cv.getContext('2d', { willReadFrequently: true }); ctx.drawImage(maskImg, 0, 0, W, H);
    const d = ctx.getImageData(0, 0, W, H).data; let minA = 255;
    for (let i = 3; i < d.length; i += 4) { if (d[i] < minA) minA = d[i]; if (minA < 250) break; }
    const off = minA < 250 ? 3 : 0, m = new Uint8Array(W * H); let on = 0;
    for (let i = 0, j = 0; i < d.length; i += 4, j++) if (d[i + off] > 127) { m[j] = 1; on++; }
    return { m, coverage: on / (W * H) };
  }

  /** Width of the body at row y: contiguous run of silhouette pixels that contains the centre line. */
  function rowRun(m, W, y, cx, maxGap) {
    y = clamp(Math.round(y), 0, m.length / W - 1); const o = y * W;
    let x = Math.round(clamp(cx, 0, W - 1)), found = m[o + x] === 1;
    for (let d = 1; !found && d < W * 0.12; d++) { if (m[o + clamp(x - d, 0, W - 1)]) { x = clamp(x - d, 0, W - 1); found = true; } else if (m[o + clamp(x + d, 0, W - 1)]) { x = clamp(x + d, 0, W - 1); found = true; } }
    if (!found) return null;
    let l = x, r = x, gap = 0;
    for (let i = x; i >= 0; i--) { if (m[o + i]) { l = i; gap = 0; } else if (++gap > maxGap) break; }
    gap = 0;
    for (let i = x; i < W; i++) { if (m[o + i]) { r = i; gap = 0; } else if (++gap > maxGap) break; }
    return r - l + 1;
  }
  function bandWidth(m, W, H, y, cx) {
    const dy = Math.max(2, Math.round(H * 0.006)), ws = [];
    for (let k = -dy; k <= dy; k += 2) { const w = rowRun(m, W, y + k, cx, Math.max(3, Math.round(W * 0.006))); if (w) ws.push(w); }
    return median(ws);
  }
  function extent(m, W, H) {
    const need = 3; let top = -1, bottom = -1;
    for (let y = 0; y < H && top < 0; y++) { let c = 0; for (let x = 0; x < W; x++) if (m[y * W + x]) c++; if (c >= need) top = y; }
    for (let y = H - 1; y >= 0 && bottom < 0; y--) { let c = 0; for (let x = 0; x < W; x++) if (m[y * W + x]) c++; if (c >= need) bottom = y; }
    return { top, bottom };
  }
  const ellipse = (w, d) => { const a = w / 2, b = d / 2; return Math.PI * (3 * (a + b) - Math.sqrt((3 * a + b) * (a + 3 * b))); };

  /** Landmarks, mask, scale and torso levels for one photo. Returns { problems } when the photo is not usable. */
  async function analyse(pose, file, heightCm, needFront) {
    const cv = await toCanvas(file), W = cv.width, H = cv.height;
    const r = await detect(pose, cv);
    if (!r.poseLandmarks || !r.segmentationMask) return { problems: ['We could not find a person in the photo. Stand alone, full body in frame, in good light.'] };
    const L = r.poseLandmarks.map(p => ({ x: p.x * W, y: p.y * H, v: p.visibility == null ? 1 : p.visibility }));
    const { m, coverage } = readMask(r.segmentationMask, W, H);
    const problems = [];
    const lowFront = KEY.filter(i => L[i].v < 0.5);
    if (needFront && lowFront.length) problems.push('We could not see your whole body clearly (head, shoulders, hips and feet must all be visible).');
    const { top, bottom } = extent(m, W, H);
    if (top < 0) return { problems: ['We could not outline your body. Use a plain background that contrasts with your clothes.'] };
    if (top <= 1 || bottom >= H - 2) problems.push('Your head to your feet must fit inside the photo, with a little space above and below.');
    if (coverage < 0.04 || coverage > 0.8) problems.push('Stand so your body fills about half of the photo height, alone in the frame.');

    const mid = (a, b, k) => (L[a][k] + L[b][k]) / 2;
    const eyeY = mid(2, 5, 'y'), soleY = (L[29].y + L[30].y + L[31].y + L[32].y) / 4;
    const eyeStature = (soleY - eyeY) / CAL.eyeHeightFraction, maskStature = bottom - top;
    let statureFlag = false, stature = eyeStature;
    if (maskStature > 0 && Math.abs(maskStature - eyeStature) / eyeStature <= 0.08) stature = (maskStature + eyeStature) / 2; else statureFlag = true;
    if (!(stature > H * 0.3)) problems.push('We could not measure your height in the photo. Retake it from head to feet.');
    const shY = mid(11, 12, 'y'), hipY = mid(23, 24, 'y'), T = hipY - shY;
    const S = Math.hypot(L[11].x - L[12].x, L[11].y - L[12].y);
    if (needFront) {
      const tilt = Math.abs(Math.atan2(L[11].y - L[12].y, L[11].x - L[12].x) * 180 / Math.PI);
      const t = Math.min(tilt, 180 - tilt);
      if (t > 10) problems.push('Keep your shoulders level and stand straight.');
      if (T > 0 && S / T < 0.55) problems.push('Face the camera straight on, with arms slightly away from your body.');
    }
    if (!(T > 0)) problems.push('We could not locate your torso. Retake the photo.');
    const vis = KEY.reduce((a, i) => a + clamp((L[i].v - 0.5) / 0.45, 0, 1), 0) / KEY.length;
    return { problems, L, m, W, H, scale: heightCm / stature, shY, hipY, T, S, vis, coverage, statureFlag,
             cxS: mid(11, 12, 'x'), cxH: mid(23, 24, 'x'), cxAll: (L[11].x + L[12].x + L[23].x + L[24].x) / 4 };
  }

  const rowOf = (a, k) => a.shY + CAL.levels[k] * a.T;

  /**
   * Measure bust, waist and hips (cm) from a front photo and an optional side photo.
   * @returns {Promise<{problems:string[], bustCm?, waistCm?, hipsCm?, quality?, usedSide?, flags?:string[]}>}
   */
  async function measure(frontFile, sideFile, o) {
    const pose = await getPose();
    const f = await analyse(pose, frontFile, o.heightCm, true);
    if (f.problems.length) return { problems: f.problems };
    const flags = [];
    if (f.statureFlag) flags.push('Your height in the photo did not agree with the landmarks, so the scale is less certain.');
    const Scm = f.S * f.scale;

    let s = null, sideNote = null;
    if (sideFile) {
      s = await analyse(pose, sideFile, o.heightCm, false);
      if (s.problems.length || !(s.shY && s.hipY)) { sideNote = 'The side photo could not be used (' + (s.problems[0] || 'unclear pose').toLowerCase().replace(/\.$/, '') + '). Used the front photo only.'; s = null; }
    }
    const out = {}; let clamps = 0; const dr = CAL.depthToWidth[o.audience === 'Men' ? 'Men' : 'Women'], bd = CAL.buildDepth[o.build] || 1;
    for (const k of ['bust', 'waist', 'hips']) {
      const cx = k === 'bust' ? f.cxS : k === 'hips' ? f.cxH : (f.cxS + f.cxH) / 2;
      const wpx = bandWidth(f.m, f.W, f.H, rowOf(f, k), cx);
      if (!wpx) return { problems: ['We could not outline your torso at the ' + k + ' line. Use a plain background and keep arms slightly away from your body.'] };
      let w = wpx * f.scale; const [lo, hi] = CAL.bandOfShoulder[k];
      if (w > hi * Scm) { w = hi * Scm; clamps++; } else if (w < lo * Scm) { w = lo * Scm; clamps++; }
      let d = w * dr[k] * bd;
      if (s) {
        const dpx = bandWidth(s.m, s.W, s.H, rowOf(s, k), s.cxAll);
        const dm = dpx ? dpx * s.scale : null;
        if (dm && dm / w >= CAL.depthBand[0] && dm / w <= CAL.depthBand[1]) d = dm; else clamps++;
      }
      out[k + 'Cm'] = Math.round(ellipse(w, d) * 10) / 10;
    }
    if (clamps) flags.push('Part of your outline looked unusual (for example arms touching your body), so it was adjusted.');
    if (sideNote) flags.push(sideNote);
    const quality = clamp(0.55 * f.vis + 0.25 * clamp(1 - Math.abs(f.coverage - 0.3) / 0.3, 0, 1) + (s ? 0.2 : 0.1) - 0.12 * clamps - (f.statureFlag ? 0.08 : 0), 0.05, 1);
    return { problems: [], ...out, quality, usedSide: !!s, flags };
  }

  window.FitPose = { measure, preload: () => getPose().then(() => true).catch(() => false), CAL };
})();
