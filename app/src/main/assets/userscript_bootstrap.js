(function () {
  "use strict";

  const cfg = typeof __YUUKA_RUNTIME_BOOTSTRAP__ !== "undefined"
    ? __YUUKA_RUNTIME_BOOTSTRAP__
    : (typeof window !== "undefined" ? window.__YUUKA_RUNTIME_BOOTSTRAP__ : null);

  if (typeof window !== "undefined" && "__YUUKA_RUNTIME_BOOTSTRAP__" in window) {
    try {
      delete window.__YUUKA_RUNTIME_BOOTSTRAP__;
    } catch (_) {
      window.__YUUKA_RUNTIME_BOOTSTRAP__ = undefined;
    }
  }

  if (!cfg || typeof cfg.token !== "string" || !Array.isArray(cfg.scripts)) {
    return;
  }

  const TOKEN = cfg.token;
  const STATE_SYM = Symbol.for("__yuuka_state_" + TOKEN);
  const REG_SYM = Symbol.for("__yuuka_reg_" + TOKEN);

  const STANDARD_SCHEMES = new Set(["http", "https", "file", "ftp", "ws", "wss"]);
  const TLD_REGEX_PART =
    "(?:(?:com|net|org|edu|gov|ac|co|ne|or|go|me)\\.[a-z]{2}|" +
    "com|org|net|edu|gov|mil|int|info|biz|name|pro|" +
    "aero|asia|cat|coop|jobs|mobi|museum|tel|travel|arpa|" +
    "io|dev|app|ai|me|tv|cc|co|gg|im|fm|la|to|ly|" +
    "xyz|top|site|online|club|vip|shop|store|tech|cloud|" +
    "space|live|life|news|work|page|zone|run|fun|pub|" +
    "ink|wiki|moe|icu|ooo|" +
    "cn|jp|kr|tw|hk|mo|sg|my|th|vn|id|ph|in|" +
    "uk|de|fr|ru|it|nl|es|pt|se|no|fi|dk|pl|" +
    "ch|at|be|ie|cz|hu|ro|gr|tr|il|ua|by|kz|" +
    "us|ca|mx|br|ar|cl|au|nz|za|eu)";

  const hasOwn = Object.prototype.hasOwnProperty;

  function postBridge(payload) {
    const bridge = window.__yuukaGmBridge;
    if (!bridge || typeof bridge.postMessage !== "function") {
      return false;
    }
    bridge.postMessage(JSON.stringify(Object.assign({ token: TOKEN }, payload)));
    return true;
  }

  function cloneValue(val) {
    if (val === null || typeof val !== "object") {
      return val;
    }
    try {
      return typeof structuredClone === "function"
        ? structuredClone(val)
        : JSON.parse(JSON.stringify(val));
    } catch (_) {
      return val;
    }
  }

  function defaultPort(scheme) {
    if (scheme === "http" || scheme === "ws") return 80;
    if (scheme === "https" || scheme === "wss") return 443;
    if (scheme === "ftp") return 21;
    return null;
  }

  function splitHostAndPort(authority) {
    if (authority.startsWith("[")) {
      const closeIdx = authority.indexOf("]");
      if (closeIdx < 0) return null;
      const host = authority.slice(0, closeIdx + 1);
      const tail = authority.slice(closeIdx + 1);
      if (!tail) return [host, null];
      if (tail.startsWith(":")) return [host, tail.slice(1)];
      return null;
    }
    const colonIdx = authority.indexOf(":");
    if (colonIdx < 0) return [authority, null];
    return [authority.slice(0, colonIdx), authority.slice(colonIdx + 1)];
  }

  function parseUrl(rawUrl) {
    const trimmed = String(rawUrl || "").trim();
    if (!trimmed) return null;
    const colonIdx = trimmed.indexOf(":");
    if (colonIdx <= 0) return null;
    const scheme = trimmed.slice(0, colonIdx).toLowerCase();
    const afterColon = trimmed.slice(colonIdx + 1);
    if (!afterColon.startsWith("//")) {
      return {
        raw: trimmed,
        scheme: scheme,
        host: "",
        effectivePort: null,
        pathAndQuery: afterColon.split("#")[0],
      };
    }
    const rest = afterColon.slice(2);
    let pathStart = -1;
    for (let i = 0; i < rest.length; i++) {
      const c = rest[i];
      if (c === "/" || c === "?" || c === "#") {
        pathStart = i;
        break;
      }
    }
    const rawAuthority = pathStart < 0 ? rest : rest.slice(0, pathStart);
    const tail = pathStart < 0 ? "" : rest.slice(pathStart);
    const atIdx = rawAuthority.lastIndexOf("@");
    const noUserInfo = atIdx >= 0 ? rawAuthority.slice(atIdx + 1) : rawAuthority;
    const hostPort = scheme === "file" ? [rawAuthority, null] : splitHostAndPort(noUserInfo);
    if (!hostPort) return null;
    const host = hostPort[0].toLowerCase().replace(/\.+$/, "");
    const explicitPort = hostPort[1] ? Number(hostPort[1]) : null;
    const effectivePort = Number.isFinite(explicitPort) ? explicitPort : defaultPort(scheme);
    const withoutHash = tail.split("#")[0];
    const pathAndQuery = !withoutHash ? "/" : (withoutHash.startsWith("/") ? withoutHash : "/" + withoutHash);
    return {
      raw: trimmed,
      scheme: scheme,
      host: host,
      effectivePort: effectivePort,
      pathAndQuery: pathAndQuery,
    };
  }

  const globRegexCache = new Map();
  const literalRegexCache = new Map();

  function globToRegex(glob, expandTld) {
    const cacheKey = (expandTld ? "1:" : "0:") + glob;
    const cached = globRegexCache.get(cacheKey);
    if (cached) return cached;
    let out = "^";
    let i = 0;
    while (i < glob.length) {
      if (expandTld && glob.slice(i, i + 4).toLowerCase() === ".tld") {
        const nextChar = i + 4 < glob.length ? glob[i + 4] : "";
        if (!nextChar || "/:*?#".includes(nextChar)) {
          out += "\\." + TLD_REGEX_PART + "(?=[/:?#]|$)";
          i += 4;
          continue;
        }
      }
      const ch = glob[i];
      if (ch === "*") {
        out += ".*";
      } else if ("\\.+?^$()[]{}|".includes(ch)) {
        out += "\\" + ch;
      } else {
        out += ch;
      }
      i++;
    }
    out += "$";
    const re = new RegExp(out);
    if (globRegexCache.size < 512) globRegexCache.set(cacheKey, re);
    return re;
  }

  function matchPattern(rawPattern, parsedUrl) {
    const pattern = String(rawPattern || "").trim();
    if (!pattern) return false;
    if (pattern === "<all_urls>") {
      return STANDARD_SCHEMES.has(parsedUrl.scheme);
    }
    const schemeSep = pattern.indexOf("://");
    if (schemeSep <= 0) return false;
    const schemePattern = pattern.slice(0, schemeSep).toLowerCase();
    const rest = pattern.slice(schemeSep + 3);
    const slashIdx = rest.indexOf("/");
    if (slashIdx < 0) return false;
    const hostPortPattern = rest.slice(0, slashIdx);
    const pathPattern = rest.slice(slashIdx);

    const schemeOk = schemePattern === "*"
      ? (parsedUrl.scheme === "http" || parsedUrl.scheme === "https")
      : parsedUrl.scheme === schemePattern;
    if (!schemeOk) return false;

    if (parsedUrl.scheme === "file") {
      if (hostPortPattern !== "" && hostPortPattern !== "*") return false;
    } else {
      if (!hostPortPattern || !parsedUrl.host) return false;
      const hp = splitHostAndPort(hostPortPattern);
      if (!hp) return false;
      const pHost = hp[0].toLowerCase().replace(/\.+$/, "");
      const pPort = hp[1];
      if (pPort != null && pPort !== "*") {
        const expected = Number(pPort);
        if (!Number.isFinite(expected) || parsedUrl.effectivePort !== expected) return false;
      }
      if (pHost === "*") {
      } else if (pHost.startsWith("*.")) {
        const base = pHost.slice(2);
        if (!base || base.includes("*")) return false;
        if (parsedUrl.host !== base && !parsedUrl.host.endsWith("." + base)) return false;
      } else if (pHost.includes("*") || parsedUrl.host !== pHost) {
        return false;
      }
    }

    return globToRegex(pathPattern, false).test(parsedUrl.pathAndQuery);
  }

  function parseRegexLiteral(literal) {
    if (literalRegexCache.has(literal)) return literalRegexCache.get(literal);
    let closingSlash = -1;
    for (let i = literal.length - 1; i >= 1; i--) {
      if (literal[i] === "/") {
        let backslashes = 0;
        let p = i - 1;
        while (p >= 0 && literal[p] === "\\") {
          backslashes++;
          p--;
        }
        if (backslashes % 2 === 0 && /^[gimsuy]*$/.test(literal.slice(i + 1))) {
          closingSlash = i;
          break;
        }
      }
    }
    if (closingSlash <= 0) return null;
    const body = literal.slice(1, closingSlash);
    const flags = literal.slice(closingSlash + 1).replace(/[gy]/g, "");
    try {
      const re = new RegExp(body, flags);
      if (literalRegexCache.size < 256) literalRegexCache.set(literal, re);
      return re;
    } catch (_) {
      return null;
    }
  }

  function matchIncludePattern(rawPattern, parsedUrl) {
    const pattern = String(rawPattern || "").trim();
    if (!pattern) return false;
    if (pattern.startsWith("/")) {
      const re = parseRegexLiteral(pattern);
      if (re) {
        try {
          return re.test(parsedUrl.raw);
        } catch (_) {
          return false;
        }
      }
    }
    if (pattern === "*") {
      return STANDARD_SCHEMES.has(parsedUrl.scheme);
    }
    if (!pattern.includes("://") && !pattern.startsWith("*")) {
      const colon = pattern.indexOf(":");
      if (colon > 0 && pattern.slice(0, colon).toLowerCase() !== parsedUrl.scheme) {
        return false;
      }
    } else if (!STANDARD_SCHEMES.has(parsedUrl.scheme) &&
      !pattern.toLowerCase().startsWith(parsedUrl.scheme + ":")) {
      return false;
    }
    return globToRegex(pattern, true).test(parsedUrl.raw);
  }

  function matchesScriptUrl(script, url) {
    const parsed = parseUrl(url);
    if (!parsed) return false;
    if (Array.isArray(script.excludeMatches) && script.excludeMatches.some((p) => matchPattern(p, parsed))) {
      return false;
    }
    if (Array.isArray(script.excludes) && script.excludes.some((p) => matchIncludePattern(p, parsed))) {
      return false;
    }
    const hasMatches = Array.isArray(script.matches) && script.matches.length > 0;
    const hasIncludes = Array.isArray(script.includes) && script.includes.length > 0;
    if (!hasMatches && !hasIncludes) {
      return STANDARD_SCHEMES.has(parsed.scheme);
    }
    if (hasMatches && script.matches.some((p) => matchPattern(p, parsed))) return true;
    if (hasIncludes && script.includes.some((p) => matchIncludePattern(p, parsed))) return true;
    return false;
  }

  function getOrCreateRuntime() {
    if (window[STATE_SYM]) {
      return window[STATE_SYM];
    }

    const runtime = {
      scriptsById: new Map(),
      runners: new Map(),
      executedIds: new Set(),
      pendingRunIds: new Set(),
      kvByScript: new Map(),
      listenersByScript: new Map(),
      menuCallbacks: new Map(),
      xhrRequests: new Map(),
      downloadRequests: new Map(),
      reqCounter: 0,
      menuCounter: 0,
      listenerCounter: 0,
      domReady: document.readyState !== "loading",
      bodyObserved: false,
      spaHooked: false,
      anchorHooked: false,
      bridgeHooked: false,
    };

    Object.defineProperty(window, STATE_SYM, {
      value: runtime,
      enumerable: false,
      configurable: false,
      writable: false,
    });

    Object.defineProperty(window, REG_SYM, {
      value: function (tokenArg, scriptId, fn) {
        if (tokenArg !== TOKEN || typeof fn !== "function") return;
        runtime.runners.set(scriptId, fn);
        if (runtime.pendingRunIds.has(scriptId)) {
          runtime.pendingRunIds.delete(scriptId);
          const script = runtime.scriptsById.get(scriptId);
          if (script) {
            scheduleOrExecuteScript(runtime, script);
          }
        }
      },
      enumerable: false,
      configurable: false,
      writable: false,
    });

    Object.defineProperty(window, "__yuukaInvokeMenu", {
      value: function (commandId) {
        const cb = runtime.menuCallbacks.get(String(commandId));
        if (typeof cb !== "function") return;
        try {
          cb();
        } catch (err) {
          console.error("[Yuuka Userscript] menu command error:", err);
        }
      },
      enumerable: false,
      configurable: true,
      writable: true,
    });

    hookBridgeListener(runtime);
    if (window === window.top) {
      postBridge({ type: "page_init", url: location.href });
    }
    hookDomLifecycle(runtime);
    hookSpaNavigation(runtime);
    hookAnchorBlobDownload(runtime);

    return runtime;
  }

  function hookBridgeListener(runtime) {
    if (runtime.bridgeHooked) return;
    const bridge = window.__yuukaGmBridge;
    if (!bridge) return;
    runtime.bridgeHooked = true;

    const onMessage = function (event) {
      let msg;
      try {
        msg = typeof event.data === "string" ? JSON.parse(event.data) : event.data;
      } catch (_) {
        return;
      }
      if (!msg || typeof msg !== "object") return;
      if (msg.type === "gm_xhr_event") {
        handleXhrEvent(runtime, msg);
      } else if (
        msg.type === "gm_download_progress" ||
        msg.type === "gm_download_done" ||
        msg.type === "gm_download_error"
      ) {
        handleDownloadEvent(runtime, msg);
      }
    };

    if (typeof bridge.addEventListener === "function") {
      bridge.addEventListener("message", onMessage);
    } else {
      const prev = bridge.onmessage;
      bridge.onmessage = function (ev) {
        if (typeof prev === "function") prev.call(this, ev);
        onMessage(ev);
      };
    }
  }

  function handleXhrEvent(runtime, msg) {
    const entry = runtime.xhrRequests.get(msg.reqId);
    if (!entry || entry.aborted) return;

    const details = entry.details;
    const eventType = msg.event;

    if (eventType === "progress") {
      if (typeof details.onprogress === "function") {
        try {
          details.onprogress({
            lengthComputable: Boolean(msg.lengthComputable),
            loaded: Number(msg.loaded || 0),
            total: Number(msg.total || 0),
            finalUrl: msg.finalUrl || details.url,
            status: Number(msg.status || 0),
            statusText: msg.statusText || "",
            responseHeaders: msg.responseHeaders || "",
          });
        } catch (err) {
          console.error("[Yuuka Userscript] GM_xhr onprogress error:", err);
        }
      }
      return;
    }

    if (eventType === "readystatechange") {
      if (typeof details.onreadystatechange === "function") {
        try {
          details.onreadystatechange({
            readyState: Number(msg.readyState || 2),
            status: Number(msg.status || 0),
            statusText: msg.statusText || "",
            responseHeaders: msg.responseHeaders || "",
            finalUrl: msg.finalUrl || details.url,
            response: null,
            responseText: "",
            responseXML: null,
            context: details.context,
          });
        } catch (err) {
          console.error("[Yuuka Userscript] GM_xhr onreadystatechange error:", err);
        }
      }
      return;
    }

    runtime.xhrRequests.delete(msg.reqId);

    if (eventType === "error" || eventType === "timeout" || eventType === "abort") {
      const errObj = {
        readyState: 4,
        status: Number(msg.status || 0),
        statusText: msg.statusText || "",
        responseHeaders: msg.responseHeaders || "",
        finalUrl: msg.finalUrl || details.url,
        error: msg.errorMessage || eventType,
        context: details.context,
      };
      const cb = eventType === "timeout"
        ? details.ontimeout
        : (eventType === "abort" ? details.onabort : details.onerror);
      if (typeof cb === "function") {
        try {
          cb(errObj);
        } catch (err) {
          console.error("[Yuuka Userscript] GM_xhr callback error:", err);
        }
      }
      if (typeof details.onloadend === "function") {
        try {
          details.onloadend(errObj);
        } catch (_) {}
      }
      if (entry.reject) entry.reject(errObj);
      return;
    }

    if (eventType === "load") {
      const responseType = String(details.responseType || "").toLowerCase();
      const mimeType = msg.mimeType || "application/octet-stream";

      const finalize = function (responseVal, responseTextVal, responseXmlVal) {
        if (entry.aborted) return;
        const resObj = {
          readyState: 4,
          status: Number(msg.status || 0),
          statusText: msg.statusText || "",
          responseHeaders: msg.responseHeaders || "",
          finalUrl: msg.finalUrl || details.url,
          response: responseVal,
          responseText: responseTextVal,
          responseXML: responseXmlVal,
          context: details.context,
        };
        if (typeof details.onreadystatechange === "function") {
          try {
            details.onreadystatechange(resObj);
          } catch (_) {}
        }
        if (typeof details.onload === "function") {
          try {
            details.onload(resObj);
          } catch (err) {
            console.error("[Yuuka Userscript] GM_xhr onload error:", err);
          }
        }
        if (typeof details.onloadend === "function") {
          try {
            details.onloadend(resObj);
          } catch (_) {}
        }
        if (entry.resolve) entry.resolve(resObj);
      };

      if (responseType === "blob" || responseType === "arraybuffer") {
        const b64 = msg.bodyBase64 || "";
        fetch("data:" + mimeType + ";base64," + b64)
          .then((r) => (responseType === "arraybuffer" ? r.arrayBuffer() : r.blob()))
          .then((decoded) => finalize(decoded, "", null))
          .catch((err) => {
            const failObj = {
              readyState: 4,
              status: Number(msg.status || 0),
              statusText: msg.statusText || "",
              responseHeaders: msg.responseHeaders || "",
              finalUrl: msg.finalUrl || details.url,
              error: String(err && err.message ? err.message : err),
              context: details.context,
            };
            if (typeof details.onerror === "function") details.onerror(failObj);
            if (entry.reject) entry.reject(failObj);
          });
        return;
      }

      const text = msg.bodyText == null ? "" : String(msg.bodyText);
      if (responseType === "json") {
        let parsedJson = null;
        try {
          parsedJson = JSON.parse(text.replace(/^\uFEFF/, ""));
        } catch (_) {
          parsedJson = null;
        }
        finalize(parsedJson, text, null);
        return;
      }

      let xmlDoc = null;
      if (responseType === "document" || mimeType.includes("xml")) {
        try {
          const docType = mimeType.includes("xml") && !mimeType.includes("html")
            ? "text/xml"
            : "text/html";
          xmlDoc = new DOMParser().parseFromString(text, docType);
        } catch (_) {
          xmlDoc = null;
        }
      }
      const responseVal = responseType === "document" ? xmlDoc : text;
      finalize(responseVal, text, xmlDoc);
    }
  }

  function handleDownloadEvent(runtime, msg) {
    const entry = runtime.downloadRequests.get(msg.reqId);
    if (!entry || entry.aborted) return;

    const opts = entry.options;
    if (msg.type === "gm_download_progress") {
      if (typeof opts.onprogress === "function") {
        try {
          opts.onprogress({
            lengthComputable: Boolean(msg.lengthComputable),
            loaded: Number(msg.loaded || 0),
            total: Number(msg.total || 0),
          });
        } catch (_) {}
      }
      return;
    }

    runtime.downloadRequests.delete(msg.reqId);

    if (msg.type === "gm_download_done") {
      if (typeof opts.onload === "function") {
        try {
          opts.onload();
        } catch (err) {
          console.error("[Yuuka Userscript] GM_download onload error:", err);
        }
      }
      if (entry.resolve) entry.resolve();
      return;
    }

    if (msg.type === "gm_download_error") {
      const errObj = {
        error: msg.error || "not_succeeded",
        details: msg.details || "",
      };
      if (typeof opts.onerror === "function") {
        try {
          opts.onerror(errObj);
        } catch (_) {}
      }
      if (entry.reject) entry.reject(errObj);
    }
  }

  function readBlobAsBase64(blob) {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = function () {
        const result = String(reader.result || "");
        const commaIdx = result.indexOf(",");
        resolve(commaIdx >= 0 ? result.slice(commaIdx + 1) : result);
      };
      reader.onerror = function () {
        reject(reader.error || new Error("Failed to read Blob"));
      };
      reader.readAsDataURL(blob);
    });
  }

  function deriveFilename(urlStr, explicitName) {
    if (explicitName && String(explicitName).trim()) {
      return String(explicitName).trim();
    }
    try {
      const parsed = new URL(urlStr, location.href);
      const seg = parsed.pathname.split("/").filter(Boolean).pop();
      if (seg) return decodeURIComponent(seg);
    } catch (_) {}
    return "download";
  }

  function startGmDownload(runtime, urlOrOpts, maybeName, resolvePromise, rejectPromise) {
    const opts = (typeof urlOrOpts === "object" && urlOrOpts !== null && !(urlOrOpts instanceof Blob))
      ? Object.assign({}, urlOrOpts)
      : { url: urlOrOpts, name: maybeName };

    const reqId = "dl_" + (++runtime.reqCounter);
    const entry = {
      reqId: reqId,
      options: opts,
      aborted: false,
      resolve: resolvePromise,
      reject: rejectPromise,
    };
    runtime.downloadRequests.set(reqId, entry);

    const failEarly = function (errCode, detailMsg) {
      if (entry.aborted) return;
      runtime.downloadRequests.delete(reqId);
      const errObj = { error: errCode || "not_succeeded", details: detailMsg || "" };
      if (typeof opts.onerror === "function") {
        try {
          opts.onerror(errObj);
        } catch (_) {}
      }
      if (rejectPromise) rejectPromise(errObj);
    };

    const source = opts.url;
    if (source instanceof Blob) {
      const filename = deriveFilename("", opts.name);
      readBlobAsBase64(source)
        .then((base64) => {
          if (entry.aborted) return;
          const ok = postBridge({
            type: "gm_download_blob",
            reqId: reqId,
            filename: filename,
            mimeType: source.type || "application/octet-stream",
            base64: base64,
          });
          if (!ok) failEarly("not_enabled", "Bridge unavailable");
        })
        .catch((err) => failEarly("not_succeeded", String(err && err.message ? err.message : err)));
    } else if (typeof source === "string") {
      if (source.startsWith("blob:")) {
        const filename = deriveFilename("", opts.name);
        fetch(source)
          .then((r) => {
            if (!r.ok) throw new Error("Blob fetch HTTP " + r.status);
            return r.blob();
          })
          .then((blob) =>
            readBlobAsBase64(blob).then((base64) => ({ blob: blob, base64: base64 }))
          )
          .then(({ blob, base64 }) => {
            if (entry.aborted) return;
            const ok = postBridge({
              type: "gm_download_blob",
              reqId: reqId,
              filename: filename,
              mimeType: blob.type || "application/octet-stream",
              base64: base64,
            });
            if (!ok) failEarly("not_enabled", "Bridge unavailable");
          })
          .catch((err) => failEarly("not_succeeded", String(err && err.message ? err.message : err)));
      } else if (source.startsWith("data:")) {
        const filename = deriveFilename("", opts.name);
        const commaIdx = source.indexOf(",");
        if (commaIdx > 5) {
          const header = source.slice(5, commaIdx);
          const mimeType = header.split(";")[0] || "application/octet-stream";
          if (header.toLowerCase().endsWith(";base64")) {
            const base64 = source.slice(commaIdx + 1);
            const ok = postBridge({
              type: "gm_download_blob",
              reqId: reqId,
              filename: filename,
              mimeType: mimeType,
              base64: base64,
            });
            if (!ok) failEarly("not_enabled", "Bridge unavailable");
          } else {
            fetch(source)
              .then((r) => r.blob())
              .then((blob) => readBlobAsBase64(blob).then((base64) => ({ blob, base64 })))
              .then(({ blob, base64 }) => {
                if (entry.aborted) return;
                const ok = postBridge({
                  type: "gm_download_blob",
                  reqId: reqId,
                  filename: filename,
                  mimeType: blob.type || mimeType,
                  base64: base64,
                });
                if (!ok) failEarly("not_enabled", "Bridge unavailable");
              })
              .catch((err) => failEarly("not_succeeded", String(err && err.message ? err.message : err)));
          }
        } else {
          failEarly("not_succeeded", "Invalid data URI");
        }
      } else {
        let resolvedUrl = source;
        try {
          resolvedUrl = new URL(source, location.href).href;
        } catch (_) {}
        const filename = deriveFilename(resolvedUrl, opts.name);
        const ok = postBridge({
          type: "gm_download_url",
          reqId: reqId,
          url: resolvedUrl,
          filename: filename,
          headers: opts.headers || {},
        });
        if (!ok) failEarly("not_enabled", "Bridge unavailable");
      }
    } else {
      failEarly("not_succeeded", "Unsupported download source");
    }

    return {
      abort: function () {
        if (entry.aborted) return;
        entry.aborted = true;
        runtime.downloadRequests.delete(reqId);
        postBridge({ type: "gm_download_abort", reqId: reqId });
      },
    };
  }

  function hookAnchorBlobDownload(runtime) {
    if (runtime.anchorHooked) return;
    runtime.anchorHooked = true;

    const triggerBlobAnchor = function (anchor) {
      const href = anchor.getAttribute("href") || "";
      if (!anchor.hasAttribute("download")) return false;
      if (!href.startsWith("blob:") && !href.startsWith("data:")) return false;
      const filename = anchor.getAttribute("download") || "download";
      startGmDownload(runtime, { url: href, name: filename });
      return true;
    };

    const origClick = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () {
      if (triggerBlobAnchor(this)) {
        return;
      }
      return origClick.apply(this, arguments);
    };

    document.addEventListener("click", function (ev) {
      if (ev.defaultPrevented) return;
      const target = ev.target;
      const anchor = target && typeof target.closest === "function" ? target.closest("a[download]") : null;
      if (anchor && triggerBlobAnchor(anchor)) {
        ev.preventDefault();
      }
    }, false);
  }

  function startGmXhr(runtime, details, resolvePromise, rejectPromise) {
    const reqId = "xhr_" + (++runtime.reqCounter);
    const opts = Object.assign({}, details || {});
    const entry = {
      reqId: reqId,
      details: opts,
      aborted: false,
      resolve: resolvePromise,
      reject: rejectPromise,
    };
    runtime.xhrRequests.set(reqId, entry);

    let resolvedUrl = String(opts.url || "");
    try {
      resolvedUrl = new URL(resolvedUrl, location.href).href;
    } catch (_) {}

    const headers = Object.assign({}, opts.headers || {});
    const hasContentType = Object.keys(headers).some((k) => k.toLowerCase() === "content-type");

    const dispatchRequest = function (bodyPayload) {
      if (entry.aborted) return;
      if (typeof opts.onloadstart === "function") {
        try {
          opts.onloadstart({ readyState: 1, context: opts.context });
        } catch (_) {}
      }
      const ok = postBridge(Object.assign({
        type: "gm_xhr",
        reqId: reqId,
        method: String(opts.method || "GET").toUpperCase(),
        url: resolvedUrl,
        headers: headers,
        timeout: Number(opts.timeout || 0),
        responseType: String(opts.responseType || "").toLowerCase(),
        overrideMimeType: opts.overrideMimeType || null,
        anonymous: Boolean(opts.anonymous),
        user: opts.user || null,
        password: opts.password || null,
      }, bodyPayload));
      if (!ok) {
        runtime.xhrRequests.delete(reqId);
        const failObj = { readyState: 4, status: 0, error: "Bridge unavailable", context: opts.context };
        if (typeof opts.onerror === "function") opts.onerror(failObj);
        if (rejectPromise) rejectPromise(failObj);
      }
    };

    const data = opts.data;
    if (data == null) {
      dispatchRequest({ dataIsBase64: false, dataText: null, dataBase64: null });
    } else if (typeof data === "string") {
      dispatchRequest({ dataIsBase64: false, dataText: data, dataBase64: null });
    } else if (data instanceof URLSearchParams) {
      if (!hasContentType) {
        headers["Content-Type"] = "application/x-www-form-urlencoded;charset=UTF-8";
      }
      dispatchRequest({ dataIsBase64: false, dataText: data.toString(), dataBase64: null });
    } else if (typeof FormData !== "undefined" && data instanceof FormData) {
      const resp = new Response(data);
      const ct = resp.headers.get("content-type");
      if (!hasContentType && ct) {
        headers["Content-Type"] = ct;
      }
      resp.blob()
        .then((blob) => readBlobAsBase64(blob))
        .then((b64) => dispatchRequest({ dataIsBase64: true, dataText: null, dataBase64: b64 }))
        .catch((err) => {
          runtime.xhrRequests.delete(reqId);
          if (typeof opts.onerror === "function") opts.onerror({ error: String(err) });
          if (rejectPromise) rejectPromise(err);
        });
    } else if (data instanceof Blob) {
      if (!hasContentType && data.type) {
        headers["Content-Type"] = data.type;
      }
      readBlobAsBase64(data)
        .then((b64) => dispatchRequest({ dataIsBase64: true, dataText: null, dataBase64: b64 }))
        .catch((err) => {
          runtime.xhrRequests.delete(reqId);
          if (typeof opts.onerror === "function") opts.onerror({ error: String(err) });
          if (rejectPromise) rejectPromise(err);
        });
    } else if (data instanceof ArrayBuffer || ArrayBuffer.isView(data)) {
      const blob = new Blob([data]);
      readBlobAsBase64(blob)
        .then((b64) => dispatchRequest({ dataIsBase64: true, dataText: null, dataBase64: b64 }))
        .catch((err) => {
          runtime.xhrRequests.delete(reqId);
          if (typeof opts.onerror === "function") opts.onerror({ error: String(err) });
          if (rejectPromise) rejectPromise(err);
        });
    } else {
      dispatchRequest({ dataIsBase64: false, dataText: String(data), dataBase64: null });
    }

    return {
      abort: function () {
        if (entry.aborted) return;
        entry.aborted = true;
        runtime.xhrRequests.delete(reqId);
        postBridge({ type: "gm_xhr_abort", reqId: reqId });
        if (typeof opts.onabort === "function") {
          try {
            opts.onabort({ readyState: 4, status: 0, context: opts.context });
          } catch (_) {}
        }
      },
    };
  }

  function gmAddStyle(css) {
    const style = document.createElement("style");
    style.type = "text/css";
    style.textContent = css == null ? "" : String(css);
    const target = document.head || document.documentElement;
    if (target) {
      target.appendChild(style);
    } else {
      const obs = new MutationObserver(function () {
        const readyTarget = document.head || document.documentElement;
        if (readyTarget) {
          obs.disconnect();
          readyTarget.appendChild(style);
        }
      });
      obs.observe(document, { childList: true });
    }
    return style;
  }

  function gmAddElement(parentOrTag, tagOrAttrs, maybeAttrs) {
    let parent = null;
    let tagName;
    let attrs;
    if (typeof parentOrTag === "string") {
      tagName = parentOrTag;
      attrs = tagOrAttrs || {};
    } else {
      parent = parentOrTag;
      tagName = tagOrAttrs;
      attrs = maybeAttrs || {};
    }
    const el = document.createElement(String(tagName));
    if (attrs && typeof attrs === "object") {
      for (const key of Object.keys(attrs)) {
        const val = attrs[key];
        if (key === "textContent") {
          el.textContent = val == null ? "" : String(val);
        } else if (val != null) {
          el.setAttribute(key, String(val));
        }
      }
    }
    const target = parent || document.head || document.documentElement;
    if (target) {
      target.appendChild(el);
    } else {
      const obs = new MutationObserver(function () {
        const readyTarget = document.head || document.documentElement;
        if (readyTarget) {
          obs.disconnect();
          readyTarget.appendChild(el);
        }
      });
      obs.observe(document, { childList: true });
    }
    return el;
  }

  function notifyListeners(listeners, key, oldVal, newVal, remote = false) {
    if (!listeners) return;
    for (const item of listeners.values()) {
      if (item.name === key) {
        try {
          item.callback(key, cloneValue(oldVal), cloneValue(newVal), remote);
        } catch (err) {
          console.error("[Yuuka Userscript] value listener error:", err);
        }
      }
    }
  }

  function buildScriptApis(runtime, script) {
    const notificationId = script.id;
    const notificationKey = cfg.notificationKeys?.[notificationId];
    if (!runtime.listenersByScript.has(script.id)) {
      runtime.listenersByScript.set(script.id, new Map());
    }
    const kv = runtime.kvByScript.get(script.id);
    const listeners = runtime.listenersByScript.get(script.id);
    const resTexts = script.resourceTexts || {};
    const resDataUris = script.resourceDataUris || {};

    function GM_getValue(key, defaultValue) {
      const k = String(key);
      return hasOwn.call(kv, k) ? cloneValue(kv[k]) : defaultValue;
    }

    function GM_setValue(key, value) {
      const k = String(key);
      if (value === undefined) {
        GM_deleteValue(k);
        return;
      }
      const oldVal = hasOwn.call(kv, k) ? kv[k] : undefined;
      const stored = cloneValue(value);
      kv[k] = stored;
      postBridge({
        type: "gm_set_value",
        scriptId: script.id,
        key: k,
        valueJson: JSON.stringify(stored),
      });
      notifyListeners(listeners, k, oldVal, stored);
    }

    function GM_deleteValue(key) {
      const k = String(key);
      const had = hasOwn.call(kv, k);
      const oldVal = had ? kv[k] : undefined;
      delete kv[k];
      postBridge({
        type: "gm_delete_value",
        scriptId: script.id,
        key: k,
      });
      if (had) {
        notifyListeners(listeners, k, oldVal, undefined);
      }
    }

    function GM_listValues() {
      return Object.keys(kv);
    }

    function GM_addValueChangeListener(name, callback) {
      const id = "vcl_" + (++runtime.listenerCounter);
      if (typeof callback === "function") {
        listeners.set(id, { name: String(name), callback: callback });
      }
      return id;
    }

    function GM_removeValueChangeListener(listenerId) {
      listeners.delete(String(listenerId));
    }

    function GM_xmlhttpRequest(details) {
      return startGmXhr(runtime, details, null, null);
    }

    function GM_download(urlOrOpts, name) {
      return startGmDownload(runtime, urlOrOpts, name, null, null);
    }

    function GM_getResourceText(name) {
      const k = String(name);
      return hasOwn.call(resTexts, k) ? resTexts[k] : null;
    }

    function GM_getResourceURL(name) {
      const k = String(name);
      return hasOwn.call(resDataUris, k) ? resDataUris[k] : null;
    }

    function GM_registerMenuCommand(caption, fn, accessKeyOrOpts) {
      const customId = accessKeyOrOpts && typeof accessKeyOrOpts === "object" && accessKeyOrOpts.id
        ? String(accessKeyOrOpts.id)
        : null;
      const publicId = customId || (script.id + ":" + (++runtime.menuCounter));
      const commandId = JSON.stringify([script.id, publicId]);
      runtime.menuCallbacks.set(commandId, fn);
      postBridge({
        type: "register_menu_command",
        scriptId: script.id,
        scriptName: script.displayName || script.name,
        commandId: commandId,
        caption: String(caption),
      });
      return publicId;
    }

    function GM_unregisterMenuCommand(commandId) {
      const id = JSON.stringify([script.id, String(commandId)]);
      runtime.menuCallbacks.delete(id);
      postBridge({
        type: "unregister_menu_command",
        commandId: id,
      });
    }

    function GM_openInTab(url, options) {
      let active = true;
      if (typeof options === "boolean") {
        active = !options;
      } else if (options && typeof options === "object" && options.active !== undefined) {
        active = Boolean(options.active);
      }
      postBridge({
        type: "gm_open_in_tab",
        url: String(url),
        active: active,
      });
      return { close: function () {}, closed: false, onclose: null };
    }

    function GM_setClipboard(text) {
      postBridge({
        type: "gm_set_clipboard",
        text: text == null ? "" : String(text),
      });
    }

    function GM_notification(detailsOrText, title, _image, _onclick) {
      let resolvedTitle = script.displayName || script.name;
      let resolvedText = "";
      if (detailsOrText && typeof detailsOrText === "object") {
        if (detailsOrText.title) resolvedTitle = String(detailsOrText.title);
        resolvedText = detailsOrText.text != null ? String(detailsOrText.text) : "";
      } else {
        if (title) resolvedTitle = String(title);
        resolvedText = detailsOrText != null ? String(detailsOrText) : "";
      }
      postBridge({
        type: "gm_notification",
        scriptId: notificationId,
        notificationKey,
        title: resolvedTitle,
        text: resolvedText,
      });
    }

    function GM_log() {
      console.log.apply(console, ["[GM:" + script.name + "]"].concat(Array.prototype.slice.call(arguments)));
    }

    const GM_info = {
      scriptHandler: "Tampermonkey",
      version: "5.4.0",
      downloadMode: "browser",
      isFirstPartyIsolation: false,
      injectInto: "page",
      scriptMetaStr: script.metaHeaderText || "",
      script: {
        name: script.name,
        namespace: script.namespace || "",
        version: script.version || "0.0.0",
        description: script.description || "",
        author: script.author || "",
        homepage: script.homepageUrl || null,
        supportURL: script.supportUrl || null,
        updateURL: script.updateUrl || null,
        downloadURL: script.downloadUrl || null,
        icon: script.iconUrl || null,
        matches: Array.isArray(script.matches) ? script.matches.slice() : [],
        includes: Array.isArray(script.includes) ? script.includes.slice() : [],
        excludes: Array.isArray(script.excludes) ? script.excludes.slice() : [],
        grants: Array.isArray(script.grants) ? script.grants.slice() : [],
        resources: Array.isArray(script.resources)
          ? script.resources.map((r) => ({ name: r.name, url: r.url, meta: r.meta, content: resTexts[r.name] || "" }))
          : [],
        "run-at": script.runAt || "document-idle",
        noframes: Boolean(script.noFrames),
      },
      yuuka: { engine: "Yuuka" },
    };

    const GM = {
      info: GM_info,
      getValue: (k, def) => Promise.resolve(GM_getValue(k, def)),
      setValue: (k, v) => Promise.resolve(GM_setValue(k, v)),
      deleteValue: (k) => Promise.resolve(GM_deleteValue(k)),
      listValues: () => Promise.resolve(GM_listValues()),
      addValueChangeListener: (n, fn) => Promise.resolve(GM_addValueChangeListener(n, fn)),
      removeValueChangeListener: (id) => Promise.resolve(GM_removeValueChangeListener(id)),
      addStyle: (css) => Promise.resolve(gmAddStyle(css)),
      addElement: (a, b, c) => Promise.resolve(gmAddElement(a, b, c)),
      getResourceText: (n) => Promise.resolve(GM_getResourceText(n)),
      getResourceUrl: (n) => Promise.resolve(GM_getResourceURL(n)),
      getResourceURL: (n) => Promise.resolve(GM_getResourceURL(n)),
      registerMenuCommand: (c, fn, o) => Promise.resolve(GM_registerMenuCommand(c, fn, o)),
      unregisterMenuCommand: (id) => Promise.resolve(GM_unregisterMenuCommand(id)),
      openInTab: (u, o) => Promise.resolve(GM_openInTab(u, o)),
      setClipboard: (t) => Promise.resolve(GM_setClipboard(t)),
      notification: (d, t, i, c) => Promise.resolve(GM_notification(d, t, i, c)),
      xmlHttpRequest: function (details) {
        let controller = null;
        const p = new Promise((resolve, reject) => {
          controller = startGmXhr(runtime, details, resolve, reject);
        });
        p.abort = function () {
          if (controller) controller.abort();
        };
        return p;
      },
      download: function (urlOrOpts, name) {
        let controller = null;
        const p = new Promise((resolve, reject) => {
          controller = startGmDownload(runtime, urlOrOpts, name, resolve, reject);
        });
        p.abort = function () {
          if (controller) controller.abort();
        };
        return p;
      },
    };

    return [
      GM_info,
      GM_getValue,
      GM_setValue,
      GM_deleteValue,
      GM_listValues,
      GM_addValueChangeListener,
      GM_removeValueChangeListener,
      GM_xmlhttpRequest,
      GM_download,
      gmAddStyle,
      gmAddElement,
      GM_getResourceText,
      GM_getResourceURL,
      GM_registerMenuCommand,
      GM_unregisterMenuCommand,
      GM_openInTab,
      GM_setClipboard,
      GM_notification,
      GM_log,
      GM,
      window,
      window,
    ];
  }

  function executeNow(runtime, script) {
    if (!runtime.kvByScript.has(script.id)) return;
    if (runtime.executedIds.has(script.id)) return;
    if (script.noFrames && window !== window.top) return;
    if (!matchesScriptUrl(script, location.href)) return;

    const fn = runtime.runners.get(script.id);
    if (typeof fn !== "function") {
      runtime.pendingRunIds.add(script.id);
      return;
    }

    runtime.executedIds.add(script.id);
    try {
      const args = buildScriptApis(runtime, script);
      fn.apply(window, args);
    } catch (err) {
      console.error("[Yuuka Userscript]", script.name, err);
    }
  }

  function scheduleOrExecuteScript(runtime, script) {
    if (runtime.executedIds.has(script.id)) return;
    if (script.noFrames && window !== window.top) return;
    if (!matchesScriptUrl(script, location.href)) return;

    if (!runtime.runners.has(script.id)) {
      runtime.pendingRunIds.add(script.id);
      return;
    }

    const runAt = script.runAt || "document-idle";
    if (runAt === "document-start") {
      executeNow(runtime, script);
    } else if (runAt === "document-body") {
      if (document.body) {
        executeNow(runtime, script);
      } else {
        ensureBodyObserver(runtime);
      }
    } else if (runAt === "document-end") {
      if (runtime.domReady || document.readyState !== "loading") {
        executeNow(runtime, script);
      }
    } else {
      if (runtime.domReady || document.readyState !== "loading") {
        setTimeout(() => executeNow(runtime, script), 0);
      }
    }
  }

  function evaluateAllScripts(runtime) {
    for (const script of runtime.scriptsById.values()) {
      scheduleOrExecuteScript(runtime, script);
    }
  }

  function ensureBodyObserver(runtime) {
    if (runtime.bodyObserved || document.body) return;
    runtime.bodyObserved = true;
    const obs = new MutationObserver(function () {
      if (document.body) {
        obs.disconnect();
        for (const script of runtime.scriptsById.values()) {
          if (script.runAt === "document-body") {
            executeNow(runtime, script);
          }
        }
      }
    });
    const root = document.documentElement || document;
    obs.observe(root, { childList: true });
    document.addEventListener("DOMContentLoaded", function () { obs.disconnect(); }, { once: true });
  }

  function hookDomLifecycle(runtime) {
    if (!runtime.domReady) {
      document.addEventListener("DOMContentLoaded", function () {
        runtime.domReady = true;
        for (const script of runtime.scriptsById.values()) {
          const runAt = script.runAt || "document-idle";
          if (runAt === "document-body" || runAt === "document-end") {
            executeNow(runtime, script);
          } else if (runAt === "document-idle") {
            setTimeout(() => executeNow(runtime, script), 0);
          }
        }
      }, { once: true });
    }
  }

  function hookSpaNavigation(runtime) {
    if (runtime.spaHooked) return;
    runtime.spaHooked = true;

    const origPushState = history.pushState;
    const origReplaceState = history.replaceState;

    history.pushState = function () {
      const res = origPushState.apply(this, arguments);
      evaluateAllScripts(runtime);
      return res;
    };

    history.replaceState = function () {
      const res = origReplaceState.apply(this, arguments);
      evaluateAllScripts(runtime);
      return res;
    };

    window.addEventListener("popstate", function () {
      evaluateAllScripts(runtime);
    });

    window.addEventListener("hashchange", function () {
      evaluateAllScripts(runtime);
    });
  }

  const runtime = getOrCreateRuntime();
  const nextIds = new Set();
  for (const script of cfg.scripts) {
    nextIds.add(script.id);
    runtime.scriptsById.set(script.id, script);
  }
  for (const existingId of Array.from(runtime.scriptsById.keys())) {
    if (!nextIds.has(existingId)) {
      runtime.scriptsById.delete(existingId);
    }
  }

  runtime.applyValue = function (id, key, hasValue, value) {
    let kv = runtime.kvByScript.get(id);
    if (!kv) {
      kv = Object.create(null);
      runtime.kvByScript.set(id, kv);
    }
    const old = kv[key];
    if (hasValue) kv[key] = value;
    else delete kv[key];
    notifyListeners(runtime.listenersByScript.get(id), key, old, hasValue ? value : undefined, true);
  };

  runtime.applyStorage = function (storage) {
    for (const [id, values] of Object.entries(storage)) {
      const kv = runtime.kvByScript.get(id);
      if (!kv) {
        runtime.kvByScript.set(id, Object.assign(Object.create(null), values));
        continue;
      }
      const next = Object.assign(Object.create(null), values);
      for (const key of new Set([...Object.keys(kv), ...Object.keys(next)])) {
        const old = kv[key];
        if (JSON.stringify(old) === JSON.stringify(next[key])) continue;
        if (hasOwn.call(next, key)) kv[key] = next[key];
        else delete kv[key];
        notifyListeners(runtime.listenersByScript.get(id), key, old, next[key], true);
      }
    }
    evaluateAllScripts(runtime);
  };
})();
