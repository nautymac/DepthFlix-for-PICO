// Runs the scripts the app sends (PageScripts.kt) and answers with what they return. Only pages named
// in the manifest get this; the pages where one signs in do not.
const port = browser.runtime.connectNative("browser");
port.onMessage.addListener((message) => {
  let value = null;
  try {
    value = message.findMedia ? findPageMedia() : eval(message.script);
  } catch (e) {
    console.error("DepthFlix bridge", e);
  }
  port.postMessage({ id: message.id, value: JSON.stringify(value === undefined ? null : value) });
});
