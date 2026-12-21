// Run with node tools/test-page-media.mjs. Exercise the same file in both engine contexts.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import vm from "node:vm";

const load = name => readFileSync(new URL("../app3d/picohome/src/main/assets/gecko/bridge/" + name, import.meta.url), "utf8");
const manifest = JSON.parse(load("manifest.json"));
assert.ok(manifest.content_scripts[0].matches.includes("https://*.instagram.com/*"));
assert.ok(manifest.content_scripts[0].matches.includes("*://*.youtube.com/*"));
assert.ok(manifest.content_scripts[0].exclude_matches.includes("https://*.instagram.com/accounts/*"));

function box(left, top, right, bottom, props) {
  return {
    getBoundingClientRect: () => ({left, top, right, bottom}),
    closest: () => null,
    contains(other) { return this === other; },
    ...props
  };
}

const video = box(0, -400, 200, 850, { readyState: 4 });
const photo = box(400, 100, 900, 500, { complete: true, naturalWidth: 500, naturalHeight: 400 });
const small = box(200, 100, 400, 300, { complete: true, naturalWidth: 200, naturalHeight: 200 });
let scroll, receive, reply;
const document = {
  querySelectorAll: () => [video],
  images: [small, photo],
  elementFromPoint: x => x < 200 ? video : x < 400 ? small : photo
};
const context = vm.createContext({
  document, window: {}, innerWidth: 1000, innerHeight: 800,
  addEventListener: (_, handle) => { scroll = handle; },
  getComputedStyle: node => ({
    visibility: "visible", opacity: 1, overflowX: "visible", overflowY: "visible", ...node.style
  }),
  browser: { runtime: { connectNative: () => ({
    onMessage: { addListener: handler => { receive = handler; } },
    postMessage: message => { reply = message; }
  }) } }
});
for (const file of manifest.content_scripts[0].js) vm.runInContext(load(file), context);
const find = vm.runInContext("(" + load("media.js") + ")", context);

function check(expected) {
  assert.equal(find(), expected);
  receive({ id: 17, findMedia: true });
  assert.equal(reply.id, 17);
  assert.equal(reply.value, JSON.stringify(expected));
}
check("video,0,0,0.2,1");
const hit = document.elementFromPoint;
const controls = box(0, 0, 200, 800);
document.elementFromPoint = () => controls;
check("video,0,0,0.2,1");
controls.closest = () => controls;
check("");
document.elementFromPoint = hit;
video.paused = true;
check("img,0.4,0.125,0.5,0.5");
video.paused = false;
video.mediaKeys = {};
photo.style = { opacity: 0 };
check("img,0.2,0.125,0.2,0.25");
video.mediaKeys = null;
video.parentElement = box(0, 100, 200, 500, { style: { overflowY: "hidden" } });
check("video,0,0.125,0.2,0.5");
document.fullscreenElement = video;
check("");
document.fullscreenElement = null;
scroll();
check("");
console.log("Media selection and bridge response checks passed.");
