(() => {
  "use strict";
  if (window !== window.top || !window.isSecureContext || window.Notification) return;
  const bridge = window.__yuukaWebNotification;
  if (!bridge) return;

  window.Notification = class Notification extends EventTarget {
    static get permission() { return "granted"; }
    static async requestPermission(callback) {
      if (typeof callback === "function") callback("granted");
      return "granted";
    }
    constructor(title, options = {}) {
      super();
      this.title = String(title).slice(0, 120);
      this.body = String(options?.body ?? "").slice(0, 500);
      bridge.postMessage(JSON.stringify({ title: this.title, body: this.body }));
    }
    close() { this.dispatchEvent(new Event("close")); }
  };
})();
