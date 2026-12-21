function findPageMedia() {
  // This also runs as a function expression in the WebView. Keep DOM references in the page.
  if (document.hidden || document.fullscreenElement || document.webkitFullscreenElement) return "";
  if (!window.__dfScrollWatch) {
    window.__dfScrollWatch = true;
    addEventListener("scroll", () => { window.__dfScrolled = Date.now(); }, { capture: true, passive: true });
  }
  if (Date.now() - window.__dfScrolled < 700) return "";
  const viewport = window.visualViewport;
  const x = viewport ? viewport.offsetLeft : 0, y = viewport ? viewport.offsetTop : 0;
  const w = viewport ? viewport.width : innerWidth, h = viewport ? viewport.height : innerHeight;
  if (!(w > 0 && h > 0)) return "";

  let best = "", area = 0;
  function consider(element, kind) {
    const rect = element.getBoundingClientRect();
    let left = Math.max(x, rect.left), right = Math.min(x + w, rect.right);
    let top = Math.max(y, rect.top), bottom = Math.min(y + h, rect.bottom);
    if (right <= left || bottom <= top || (right - left) * (bottom - top) <= area) return;

    // A carousel can have several loaded slides with only one visible inside its scroll box.
    for (let node = element; node; node = node.parentElement) {
      const css = getComputedStyle(node);
      if (css.visibility !== "visible" || +css.opacity < 0.5 || css.display === "none") return;
      if (node === element || node === document.body || node === document.documentElement) continue;
      if (css.overflowX === "visible" && css.overflowY === "visible") continue;
      const bounds = node.getBoundingClientRect();
      if (css.overflowX !== "visible") {
        left = Math.max(left, bounds.left);
        right = Math.min(right, bounds.right);
      }
      if (css.overflowY !== "visible") {
        top = Math.max(top, bounds.top);
        bottom = Math.min(bottom, bounds.bottom);
      }
    }
    const width = right - left, height = bottom - top;
    // Ignore icons and slivers. A portrait reel can be taller than the entire viewport.
    if (width < Math.max(80, w * 0.10) || height < Math.max(64, h * 0.10)) return;
    if (width * height <= area || width * height < 0.02 * w * h) return;
    const hit = document.elementFromPoint((left + right) / 2, (top + bottom) / 2);
    // Player controls can sit over the video. Reject unrelated content such as a modal dialog.
    if (!hit) return;
    const dialog = hit.closest('[role="dialog"],dialog');
    if (dialog && !dialog.contains(element)) return;
    // Reels controls and the playing video can be in separate DOM branches. Only a still
    // image needs a hit on the image or its container to distinguish overlapping slides.
    if (kind === "img" && !(hit === element || hit.contains(element) ||
        element.parentElement?.contains(hit) || element.closest("article")?.contains(hit))) return;
    area = width * height;
    best = [kind, (left - x) / w, (top - y) / h, width / w, height / h].join(",");
  }

  for (const video of document.querySelectorAll("video")) {
    if (!video.paused && !video.ended && video.readyState >= 2 && !video.mediaKeys)
      consider(video, "video");
  }
  if (best) return best;
  for (const image of document.images) {
    if (image.complete && image.naturalWidth >= 150 && image.naturalHeight >= 120)
      consider(image, "img");
  }
  return best;
}
