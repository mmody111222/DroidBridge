(() => {
  "use strict";

  const I18N = {
    ar: {
      disconnected: "غير متصل بجهاز",
      connectBtn: "اتصال بجهاز",
      downloadApk: "تحميل APK",
      pauseStream: "إيقاف البث مؤقتاً",
      resumeStream: "استئناف البث",
      screenshot: "لقطة شاشة",
      recordStart: "تسجيل فيديو",
      recordStop: "إيقاف التسجيل",
      uiOverlay: "مربعات العناصر",
      cursorToggle: "المؤشر: ON",
      pausedByTouch: "تم إيقاف التحكم مؤقتاً لأنك لمست شاشة الموبايل",
      resumeBtn: "كمل",
      emptyTitle: "افتح تطبيق AndroDive على الموبايل واضغط START",
      emptyDesc: "انسخ رابط IP:Port أو رابط النفق مع رمز الدخول، ثم اضغط اتصال بجهاز للتحكم المباشر من المتصفح أو ربط أي وكيل AI.",
      connectNow: "إدخال بيانات الجهاز الآن",
      sendText: "إرسال",
      tabVoice: "المساعد الصوتي",
      tabApps: "التطبيقات",
      loadingStream: "جاري تحميل البث المباشر...",
      webMicBtn: "تحدث (مايك)",
      stopAgentBtn: "وقف",
      clearChatBtn: "مسح",
      planTitle: "خطة التنفيذ المقترحة:",
      approvePlanBtn: "موافق / ابدأ",
      rejectPlanBtn: "إلغاء",
      voiceEmptyHint: "اسألني بالعربي المصري عن الشاشة الحالية (مثل: شايف الخطوة دي نعمل فيها إيه؟) أو اطلب تنفيذ مهمة (مثل: افتح إنستجرام وابحث عن كذا).",
      voiceInputPlaceholder: "اكتب أو اضغط المايك وتكلم بالمصري...",
      tabSettings: "الإعدادات",
      tabUiTree: "شجرة الواجهة",
      tabShell: "الطرفية Shell",
      tabFiles: "الملفات",
      tabRecordings: "التسجيلات",
      tabAi: "ربط AI / MCP",
      showSystem: "تطبيقات النظام",
      refresh: "تحديث",
      connectFirst: "اتصل بالجهاز أولاً لعرض التطبيقات المثبتة.",
      openUrlTitle: "فتح رابط على الموبايل",
      openBtn: "فتح",
      clipboardTitle: "مزامنة الحافظة (Clipboard)",
      readClip: "قراءة",
      writeClip: "نسخ للموبايل",
      notifTitle: "الإشعارات النشطة",
      scanUi: "فحص الشاشة",
      runCmd: "تنفيذ",
      goBtn: "فتح",
      uploadBtn: "رفع ملف",
      connectModalTitle: "الاتصال بجهاز أندرويد",
      serverUrlLabel: "عنوان الجهاز (LAN IP:Port أو رابط Tunnel)",
      tokenLabel: "رمز الدخول (Access Token)",
      disconnectBtn: "قطع الاتصال",
      connectSubmit: "اتصال الآن",
      typePlaceholder: "اكتب نصاً بالعربية أو الإنجليزية لإرساله للموبايل...",
      searchAppsPlaceholder: "ابحث عن تطبيق لفتحه...",
      mixedContentNote: "ملاحظة: للاتصال المباشر عبر IP محلي (HTTP) افتح رابط الموبايل مباشرة في المتصفح (http://IP:8765). أما من صفحة Cloudflare Pages (HTTPS) فاستخدم رابط Cloudflare Tunnel (https://*.trycloudflare.com) أو Tailscale HTTPS."
    },
    en: {
      disconnected: "Not connected",
      connectBtn: "Connect Device",
      downloadApk: "Download APK",
      pauseStream: "Pause Stream",
      resumeStream: "Resume Stream",
      screenshot: "Screenshot",
      recordStart: "Record MP4",
      recordStop: "Stop Recording",
      uiOverlay: "UI Boxes",
      cursorToggle: "Cursor: ON",
      pausedByTouch: "Automation paused because you touched the phone screen",
      resumeBtn: "Resume",
      emptyTitle: "Open AndroDive on Android and press START",
      emptyDesc: "Copy your LAN IP:Port or Tunnel URL with the Access Token, then connect to mirror and control your device or wire any AI agent.",
      connectNow: "Enter Device Details",
      sendText: "Send",
      tabVoice: "Voice Assistant",
      tabApps: "Apps",
      loadingStream: "Loading live screen...",
      webMicBtn: "Speak (Mic)",
      stopAgentBtn: "Stop",
      clearChatBtn: "Clear",
      planTitle: "Proposed Execution Plan:",
      approvePlanBtn: "Approve & Run",
      rejectPlanBtn: "Cancel",
      voiceEmptyHint: "Ask in Egyptian Arabic or English about the current screen, or request an action (e.g. Open Instagram and search for ...).",
      voiceInputPlaceholder: "Type or press Mic and speak...",
      tabSettings: "Settings",
      tabUiTree: "UI Tree",
      tabShell: "Shell",
      tabFiles: "Files",
      tabRecordings: "Recordings",
      tabAi: "AI / MCP",
      showSystem: "System apps",
      refresh: "Refresh",
      connectFirst: "Connect to a device first to load installed apps.",
      openUrlTitle: "Open URL on Phone",
      openBtn: "Open",
      clipboardTitle: "Clipboard Sync",
      readClip: "Read",
      writeClip: "Send to Phone",
      notifTitle: "Active Notifications",
      scanUi: "Scan UI",
      runCmd: "Run",
      goBtn: "Open",
      uploadBtn: "Upload",
      connectModalTitle: "Connect to Android Device",
      serverUrlLabel: "Device URL (LAN IP:Port or Tunnel URL)",
      tokenLabel: "Access Token",
      disconnectBtn: "Disconnect",
      connectSubmit: "Connect",
      typePlaceholder: "Type Arabic or English text to send to phone...",
      searchAppsPlaceholder: "Search installed apps...",
      mixedContentNote: "Note: For direct local HTTP IP access, open http://IP:8765 directly in your browser. From HTTPS Cloudflare Pages, connect via Cloudflare Tunnel (https://*.trycloudflare.com) or Tailscale HTTPS."
    }
  };

  const state = {
    lang: localStorage.getItem("db_lang") || "ar",
    theme: localStorage.getItem("db_theme") || "dark",
    baseUrl: localStorage.getItem("db_url") || "",
    token: localStorage.getItem("db_token") || "",
    connected: false,
    ws: null,
    streamPaused: false,
    isRecording: false,
    cursorEnabled: true,
    isPausedByUser: false,
    showOverlay: false,
    renderingFrame: false,
    firstFrameReceived: false,
    reconnectAttempts: 0,
    agentTimer: null,
    speechRec: null,
    screenW: 1080,
    screenH: 2400,
    uiElements: [],
    appsCache: [],
    frameCount: 0,
    lastFpsTick: Date.now(),
    pointerDown: null,
    infoTimer: null
  };

  const $ = (id) => document.getElementById(id);

  function showToast(msg) {
    const t = $("toast");
    t.textContent = msg;
    t.classList.remove("hidden");
    clearTimeout(t._timer);
    t._timer = setTimeout(() => t.classList.add("hidden"), 2800);
  }

  function applyLang() {
    document.documentElement.lang = state.lang;
    document.documentElement.dir = state.lang === "ar" ? "rtl" : "ltr";
    $("btnLang").textContent = state.lang === "ar" ? "EN" : "عربي";
    const dict = I18N[state.lang];
    document.querySelectorAll("[data-i18n]").forEach((el) => {
      const k = el.getAttribute("data-i18n");
      if (dict[k]) el.textContent = dict[k];
    });
    document.querySelectorAll("[data-i18n-placeholder]").forEach((el) => {
      const k = el.getAttribute("data-i18n-placeholder");
      if (dict[k]) el.setAttribute("placeholder", dict[k]);
    });
    updateDynamicLabels();
  }

  function applyTheme() {
    document.documentElement.setAttribute("data-theme", state.theme);
    $("btnTheme").textContent = state.theme === "dark" ? "Light" : "Dark";
  }

  function updateDynamicLabels() {
    const dict = I18N[state.lang];
    $("btnPauseStream").textContent = state.streamPaused ? dict.resumeStream : dict.pauseStream;
    $("btnRecordToggle").textContent = state.isRecording ? dict.recordStop : dict.recordStart;
    $("btnRecordToggle").classList.toggle("active", state.isRecording);
    $("btnCursorToggle").textContent = state.lang === "ar"
      ? `المؤشر: ${state.cursorEnabled ? "ON" : "OFF"}`
      : `Cursor: ${state.cursorEnabled ? "ON" : "OFF"}`;
    $("pauseBanner").classList.toggle("hidden", !state.isPausedByUser);
  }

  function normalizeBaseUrl(raw) {
    return (raw || "").trim().replace(/\/+$/, "");
  }

  async function api(path, options = {}) {
    if (!state.baseUrl || !state.token) {
      throw new Error("Not connected to a device");
    }
    const headers = Object.assign(
      { "X-DroidBridge-Token": state.token },
      options.headers || {}
    );
    const resp = await fetch(`${state.baseUrl}${path}`, { ...options, headers });
    if (resp.status === 401) {
      throw new Error("Unauthorized: check your Access Token");
    }
    const ct = resp.headers.get("content-type") || "";
    if (ct.includes("application/json")) {
      const data = await resp.json();
      if (!resp.ok && data.error) throw new Error(data.error);
      return data;
    }
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
    return resp;
  }

  function setControlsEnabled(enabled) {
    const ids = [
      "btnCursorToggle", "btnPauseStream", "btnScreenshot", "btnRecordToggle", "btnOverlayToggle",
      "remoteTextInput", "btnSendText", "btnSendEnter",
      "fpsRange", "qualRange", "scaleRange"
    ];
    ids.forEach((id) => { $(id).disabled = !enabled; });
    document.querySelectorAll(".key-btn").forEach((b) => { b.disabled = !enabled; });
  }

  function updateConnectionUi(online, info = null) {
    state.connected = online;
    setControlsEnabled(online);
    const pill = $("connPill");
    pill.classList.toggle("online", online && !state.isRecording);
    pill.classList.toggle("recording", online && state.isRecording);
    $("connLabel").textContent = online ? (state.isRecording ? "REC" : "ONLINE") : "OFFLINE";

    $("stageEmpty").classList.toggle("hidden", online);
    $("screenWrap").classList.toggle("hidden", !online);

    if (online && info) {
      state.screenW = info.screenWidth || state.screenW;
      state.screenH = info.screenHeight || state.screenH;
      state.isRecording = !!info.isRecording;
      if (typeof info.cursorEnabled === "boolean") state.cursorEnabled = info.cursorEnabled;
      state.isPausedByUser = !!info.isPausedByUser;
      $("deviceModelTag").textContent = `${info.manufacturer || ""} ${info.model || "Android"}`.trim();
      $("batteryTag").textContent = `${info.batteryPercent ?? "--"}%${info.isCharging ? " +" : ""}`;
      $("statusSummary").textContent = `${state.baseUrl} | Android ${info.androidVersion || ""}`;
      updateDynamicLabels();
    } else if (!online) {
      state.isPausedByUser = false;
      $("deviceModelTag").textContent = "No Device";
      $("streamFpsTag").textContent = "0 fps";
      $("batteryTag").textContent = "--%";
      $("statusSummary").textContent = I18N[state.lang].disconnected;
      updateDynamicLabels();
    }
    renderAiSnippets();
  }

  async function connectToDevice(url, token) {
    const cleanUrl = normalizeBaseUrl(url);
    const cleanToken = (token || "").trim();
    if (!cleanUrl || !cleanToken) throw new Error("URL and Token are required");

    if (window.location.protocol === "https:" && cleanUrl.startsWith("http://")) {
      throw new Error("Browser blocks HTTP calls from HTTPS pages. Open the phone HTTP URL directly, or enable Remote Internet Tunnel (HTTPS) in the Android app.");
    }

    state.baseUrl = cleanUrl;
    state.token = cleanToken;

    const info = await api("/api/info");
    localStorage.setItem("db_url", cleanUrl);
    localStorage.setItem("db_token", cleanToken);

    updateConnectionUi(true, info);
    state.firstFrameReceived = false;
    $("streamLoader").classList.remove("hidden");
    openScreenWebSocket();
    loadApps();
    loadRecordings();
    loadFiles("/sdcard");
    pollAgentStatus();

    clearInterval(state.infoTimer);
    state.infoTimer = setInterval(async () => {
      if (!state.connected) return;
      try {
        const fresh = await api("/api/info");
        updateConnectionUi(true, fresh);
      } catch (_) {}
    }, 6000);

    clearInterval(state.agentTimer);
    state.agentTimer = setInterval(() => {
      if (state.connected) pollAgentStatus();
    }, 2000);
  }

  function disconnect() {
    clearInterval(state.infoTimer);
    clearInterval(state.agentTimer);
    if (state.ws) {
      try { state.ws.close(); } catch (_) {}
      state.ws = null;
    }
    updateConnectionUi(false);
    showToast("Disconnected");
  }

  function openScreenWebSocket() {
    if (state.ws) {
      try { state.ws.close(); } catch (_) {}
    }
    const wsUrl = state.baseUrl.replace(/^http/i, "ws") + `/ws/screen?token=${encodeURIComponent(state.token)}`;
    const ws = new WebSocket(wsUrl);
    ws.binaryType = "blob";
    state.ws = ws;

    const canvas = $("screenCanvas");
    const ctx = canvas.getContext("2d");

    ws.onopen = () => {
      state.reconnectAttempts = 0;
    };

    ws.onmessage = async (ev) => {
      if (typeof ev.data === "string") {
        try {
          const msg = JSON.parse(ev.data);
          if (msg.type === "hello") {
            state.screenW = msg.screenWidth || state.screenW;
            state.screenH = msg.screenHeight || state.screenH;
            state.isRecording = !!msg.isRecording;
            if (typeof msg.cursorEnabled === "boolean") state.cursorEnabled = msg.cursorEnabled;
            state.isPausedByUser = !!msg.isPausedByUser;
            updateDynamicLabels();
            if (!msg.screenCapture) {
              fetchFallbackScreenshot();
            }
          }
        } catch (_) {}
        return;
      }

      if (state.streamPaused || state.renderingFrame) return;
      state.renderingFrame = true;
      try {
        const blob = ev.data instanceof Blob ? ev.data : new Blob([ev.data], { type: "image/jpeg" });
        if (typeof createImageBitmap === "function") {
          const bmp = await createImageBitmap(blob);
          if (canvas.width !== bmp.width || canvas.height !== bmp.height) {
            canvas.width = bmp.width;
            canvas.height = bmp.height;
            const ov = $("overlayCanvas");
            ov.width = bmp.width;
            ov.height = bmp.height;
          }
          ctx.drawImage(bmp, 0, 0);
          bmp.close();
        } else {
          await new Promise((resolve) => {
            const img = new Image();
            const url = URL.createObjectURL(blob);
            img.onload = () => {
              if (canvas.width !== img.width || canvas.height !== img.height) {
                canvas.width = img.width;
                canvas.height = img.height;
                const ov = $("overlayCanvas");
                ov.width = img.width;
                ov.height = img.height;
              }
              ctx.drawImage(img, 0, 0);
              URL.revokeObjectURL(url);
              resolve();
            };
            img.onerror = () => { URL.revokeObjectURL(url); resolve(); };
            img.src = url;
          });
        }

        if (!state.firstFrameReceived) {
          state.firstFrameReceived = true;
          $("streamLoader").classList.add("hidden");
        }
        state.frameCount++;
        const now = Date.now();
        if (now - state.lastFpsTick >= 1000) {
          $("streamFpsTag").textContent = `${state.frameCount} fps`;
          state.frameCount = 0;
          state.lastFpsTick = now;
        }
        if (state.showOverlay) drawUiOverlay();
      } catch (_) {
      } finally {
        state.renderingFrame = false;
      }
    };

    ws.onclose = () => {
      if (state.connected && state.ws === ws) {
        state.reconnectAttempts = Math.min(state.reconnectAttempts + 1, 6);
        const delayMs = Math.min(1500 * state.reconnectAttempts, 10000);
        setTimeout(() => {
          if (state.connected) openScreenWebSocket();
        }, delayMs);
      }
    };
  }

  async function fetchFallbackScreenshot() {
    try {
      const resp = await api("/api/screenshot?quality=75&scale=0.6");
      const blob = await resp.blob();
      const bmp = await createImageBitmap(blob);
      const canvas = $("screenCanvas");
      canvas.width = bmp.width;
      canvas.height = bmp.height;
      canvas.getContext("2d").drawImage(bmp, 0, 0);
      bmp.close();
      state.firstFrameReceived = true;
      $("streamLoader").classList.add("hidden");
    } catch (_) {}
  }

  function sendWsOrApi(payload) {
    if (state.ws && state.ws.readyState === WebSocket.OPEN) {
      state.ws.send(JSON.stringify(payload));
      return true;
    }
    return false;
  }

  // Interactive Touch / Swipe / Scroll on Screen Canvas
  function bindCanvasControls() {
    const canvas = $("screenCanvas");
    const ripple = $("touchRipple");

    function normCoords(ev) {
      const rect = canvas.getBoundingClientRect();
      const nx = Math.min(1, Math.max(0, (ev.clientX - rect.left) / rect.width));
      const ny = Math.min(1, Math.max(0, (ev.clientY - rect.top) / rect.height));
      return { nx, ny, px: ev.clientX - rect.left, py: ev.clientY - rect.top };
    }

    canvas.addEventListener("pointerdown", (ev) => {
      if (!state.connected) return;
      canvas.setPointerCapture(ev.pointerId);
      const c = normCoords(ev);
      state.pointerDown = { ...c, time: Date.now() };
      ripple.style.left = `${c.px}px`;
      ripple.style.top = `${c.py}px`;
      ripple.classList.remove("hidden");
    });

    canvas.addEventListener("pointerup", (ev) => {
      ripple.classList.add("hidden");
      if (!state.connected || !state.pointerDown) return;
      const start = state.pointerDown;
      state.pointerDown = null;
      const end = normCoords(ev);
      const dist = Math.hypot(end.nx - start.nx, end.ny - start.ny);
      const elapsed = Date.now() - start.time;

      if (dist < 0.025) {
        const dur = elapsed > 450 ? Math.min(elapsed, 1500) : 55;
        if (!sendWsOrApi({ type: "tap", nx: end.nx, ny: end.ny, durationMs: dur })) {
          api("/api/touch/tap", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ nx: end.nx, ny: end.ny, durationMs: dur }) }).catch(() => {});
        }
      } else {
        const dur = Math.min(Math.max(elapsed, 120), 900);
        if (!sendWsOrApi({ type: "swipe", nx1: start.nx, ny1: start.ny, nx2: end.nx, ny2: end.ny, durationMs: dur })) {
          api("/api/touch/swipe", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ nx1: start.nx, ny1: start.ny, nx2: end.nx, ny2: end.ny, durationMs: dur }) }).catch(() => {});
        }
      }
    });

    canvas.addEventListener("wheel", (ev) => {
      if (!state.connected) return;
      ev.preventDefault();
      const dir = ev.deltaY > 0 ? 1 : -1;
      const y1 = dir > 0 ? 0.68 : 0.32;
      const y2 = dir > 0 ? 0.32 : 0.68;
      sendWsOrApi({ type: "swipe", nx1: 0.5, ny1: y1, nx2: 0.5, ny2: y2, durationMs: 260 });
    }, { passive: false });
  }

  // Apps Tab
  async function loadApps() {
    if (!state.connected) return;
    const container = $("appsList");
    container.innerHTML = `<div class="state-box">Loading apps...</div>`;
    try {
      const includeSys = $("chkSystemApps").checked;
      const data = await api(`/api/apps?system=${includeSys}`);
      state.appsCache = data.apps || [];
      renderApps();
    } catch (e) {
      container.innerHTML = `<div class="state-box">${escapeHtml(e.message)}</div>`;
    }
  }

  function renderApps() {
    const q = ($("appSearch").value || "").trim().toLowerCase();
    const filtered = state.appsCache.filter((a) =>
      !q || a.name.toLowerCase().includes(q) || a.packageName.toLowerCase().includes(q)
    );
    const container = $("appsList");
    if (!filtered.length) {
      container.innerHTML = `<div class="state-box">No matching apps found.</div>`;
      return;
    }
    container.innerHTML = filtered.map((app) => `
      <div class="list-row">
        <div class="list-row-main">
          <div class="list-row-title">${escapeHtml(app.name)}</div>
          <div class="list-row-sub">${escapeHtml(app.packageName)}</div>
        </div>
        <div class="list-row-actions">
          <button type="button" class="btn btn-sm btn-primary" data-launch="${escapeHtml(app.packageName)}">Open</button>
          <button type="button" class="btn btn-sm btn-ghost" data-appinfo="${escapeHtml(app.packageName)}">Info</button>
        </div>
      </div>
    `).join("");

    container.querySelectorAll("[data-launch]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const pkg = btn.getAttribute("data-launch");
        await api("/api/apps/launch", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ packageName: pkg }) });
        showToast(`Launched ${pkg}`);
      });
    });
    container.querySelectorAll("[data-appinfo]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const pkg = btn.getAttribute("data-appinfo");
        await api("/api/settings/open", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ screen: "app_details", packageName: pkg }) });
      });
    });
  }

  // UI Tree Tab & Overlay
  async function loadUiTree() {
    if (!state.connected) return;
    const container = $("uiTreeList");
    container.innerHTML = `<div class="state-box">Scanning Accessibility UI Tree...</div>`;
    try {
      const data = await api("/api/ui-tree?flat=true");
      state.uiElements = data.elements || [];
      renderUiTree();
      if (state.showOverlay) drawUiOverlay();
    } catch (e) {
      container.innerHTML = `<div class="state-box">${escapeHtml(e.message)}</div>`;
    }
  }

  function renderUiTree() {
    const q = ($("uiFilter").value || "").trim().toLowerCase();
    const list = state.uiElements.filter((el) => {
      if (!q) return true;
      return (el.text || "").toLowerCase().includes(q) ||
        (el.desc || "").toLowerCase().includes(q) ||
        (el.id || "").toLowerCase().includes(q) ||
        (el.class || "").toLowerCase().includes(q);
    });
    const container = $("uiTreeList");
    if (!list.length) {
      container.innerHTML = `<div class="state-box">No UI elements found. Make sure Accessibility Service is ON.</div>`;
      return;
    }
    container.innerHTML = list.map((el) => {
      const label = el.text || el.desc || el.id || el.class;
      const flags = [el.clickable ? "clickable" : "", el.editable ? "editable" : "", el.scrollable ? "scrollable" : ""].filter(Boolean).join(" | ");
      return `
        <div class="list-row">
          <div class="list-row-main">
            <div class="list-row-title">${escapeHtml(label)}</div>
            <div class="list-row-sub">${escapeHtml(el.id || el.class)} | [${el.center[0]}, ${el.center[1]}] ${flags}</div>
          </div>
          <div class="list-row-actions">
            <button type="button" class="btn btn-sm btn-primary" data-tapx="${el.center[0]}" data-tapy="${el.center[1]}">Tap</button>
          </div>
        </div>
      `;
    }).join("");

    container.querySelectorAll("[data-tapx]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const x = Number(btn.getAttribute("data-tapx"));
        const y = Number(btn.getAttribute("data-tapy"));
        await api("/api/touch/tap", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ x, y }) });
        showToast(`Tapped (${x}, ${y})`);
      });
    });
  }

  function drawUiOverlay() {
    const ov = $("overlayCanvas");
    const ctx = ov.getContext("2d");
    ctx.clearRect(0, 0, ov.width, ov.height);
    if (!state.showOverlay || !state.uiElements.length) return;
    const sx = ov.width / state.screenW;
    const sy = ov.height / state.screenH;
    ctx.strokeStyle = "#10B981";
    ctx.lineWidth = 1.5;
    state.uiElements.forEach((el) => {
      if (!el.bounds) return;
      const [l, t, r, b] = el.bounds;
      ctx.strokeRect(l * sx, t * sy, (r - l) * sx, (b - t) * sy);
    });
  }

  // Shell Tab
  async function runShellCommand(cmd) {
    if (!state.connected) { showToast("Connect to a device first"); return; }
    const out = $("shellOutput");
    out.textContent += `\n$ ${cmd}\n...`;
    out.scrollTop = out.scrollHeight;
    try {
      const res = await api("/api/shell", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ command: cmd })
      });
      const text = [res.stdout, res.stderr ? `[stderr]\n${res.stderr}` : ""].filter(Boolean).join("\n");
      out.textContent = out.textContent.replace(/\.\.\.$/, "") + (text || "(no output)") + `\n[exit ${res.exitCode} in ${res.durationMs}ms]\n`;
      out.scrollTop = out.scrollHeight;
    } catch (e) {
      out.textContent += `\nError: ${e.message}\n`;
    }
  }

  // Files Tab
  async function loadFiles(path) {
    if (!state.connected) return;
    const container = $("filesList");
    container.innerHTML = `<div class="state-box">Loading directory...</div>`;
    try {
      const data = await api(`/api/files?path=${encodeURIComponent(path)}`);
      $("filePathInput").value = data.path || path;
      if (data.error) {
        container.innerHTML = `<div class="state-box">${escapeHtml(data.error)}</div>`;
        return;
      }
      const entries = data.entries || [];
      if (!entries.length) {
        container.innerHTML = `<div class="state-box">Empty directory.</div>`;
        return;
      }
      container.innerHTML = entries.map((f) => `
        <div class="list-row">
          <div class="list-row-main">
            <div class="list-row-title">${f.isDir ? "[DIR] " : ""}${escapeHtml(f.name)}</div>
            <div class="list-row-sub">${f.isDir ? "Folder" : formatBytes(f.size)}</div>
          </div>
          <div class="list-row-actions">
            ${f.isDir
              ? `<button type="button" class="btn btn-sm btn-secondary" data-open-dir="${escapeHtml(f.path)}">Open</button>`
              : `<button type="button" class="btn btn-sm btn-primary" data-dl-file="${escapeHtml(f.path)}">Download</button>`}
          </div>
        </div>
      `).join("");

      container.querySelectorAll("[data-open-dir]").forEach((btn) => {
        btn.addEventListener("click", () => loadFiles(btn.getAttribute("data-open-dir")));
      });
      container.querySelectorAll("[data-dl-file]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const p = btn.getAttribute("data-dl-file");
          window.open(`${state.baseUrl}/api/files/download?path=${encodeURIComponent(p)}&token=${encodeURIComponent(state.token)}`, "_blank");
        });
      });
    } catch (e) {
      container.innerHTML = `<div class="state-box">${escapeHtml(e.message)}</div>`;
    }
  }

  // Recordings Tab
  async function loadRecordings() {
    if (!state.connected) return;
    const container = $("recordingsList");
    try {
      const data = await api("/api/recordings");
      const recs = data.recordings || [];
      if (!recs.length) {
        container.innerHTML = `<div class="state-box">No screen recordings saved on device yet.</div>`;
        return;
      }
      container.innerHTML = recs.map((r) => `
        <div class="list-row">
          <div class="list-row-main">
            <div class="list-row-title">${escapeHtml(r.name)}</div>
            <div class="list-row-sub">${formatBytes(r.size)}</div>
          </div>
          <div class="list-row-actions">
            <a class="btn btn-sm btn-primary" href="${state.baseUrl}/api/recordings/${encodeURIComponent(r.name)}?token=${encodeURIComponent(state.token)}" target="_blank" rel="noopener">Download MP4</a>
            <button type="button" class="btn btn-sm btn-danger-outline" data-del-rec="${escapeHtml(r.name)}">Delete</button>
          </div>
        </div>
      `).join("");

      container.querySelectorAll("[data-del-rec]").forEach((btn) => {
        btn.addEventListener("click", async () => {
          const name = btn.getAttribute("data-del-rec");
          await api(`/api/recordings/${encodeURIComponent(name)}`, { method: "DELETE" });
          showToast(`Deleted ${name}`);
          loadRecordings();
        });
      });
    } catch (e) {
      container.innerHTML = `<div class="state-box">${escapeHtml(e.message)}</div>`;
    }
  }

  async function toggleRecording(forceState = null) {
    if (!state.connected) return;
    const start = forceState !== null ? forceState : !state.isRecording;
    try {
      const res = await api(start ? "/api/record/start" : "/api/record/stop", { method: "POST" });
      if (!res.ok) throw new Error(res.file || "Recording action failed");
      state.isRecording = start;
      updateConnectionUi(true);
      showToast(start ? `Recording started: ${res.file}` : `Saved recording: ${res.file}`);
      if (!start) loadRecordings();
    } catch (e) {
      showToast(e.message);
    }
  }

  function renderAiSnippets() {
    const url = state.baseUrl || "https://your-phone-tunnel.trycloudflare.com";
    const tok = state.token || "DB-YOURTOKEN";
    $("mcpConfigBlock").textContent = JSON.stringify({
      mcpServers: {
        droidbridge: {
          url: `${url}/mcp`,
          headers: {
            Authorization: `Bearer ${tok}`
          }
        }
      }
    }, null, 2);

    $("curlConfigBlock").textContent =
`# Inspect Android UI Tree
curl -H "Authorization: Bearer ${tok}" "${url}/api/ui-tree?flat=true"

# Tap element by visible text
curl -X POST -H "Authorization: Bearer ${tok}" -H "Content-Type: application/json" \\
  -d '{"text":"Settings"}' "${url}/api/ui/tap-element"

# Capture Screenshot
curl -H "Authorization: Bearer ${tok}" "${url}/api/screenshot" -o screen.jpg`;
  }

  function escapeHtml(s) {
    return String(s || "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;" }[c]));
  }

  function formatBytes(b) {
    if (!b) return "0 B";
    const k = 1024;
    const sizes = ["B", "KB", "MB", "GB"];
    const i = Math.floor(Math.log(b) / Math.log(k));
    return `${(b / Math.pow(k, i)).toFixed(i > 0 ? 1 : 0)} ${sizes[i]}`;
  }

  function openModal() {
    $("inputBaseUrl").value = state.baseUrl || (isPhoneHosted() ? window.location.origin : "");
    $("inputToken").value = state.token;
    $("connectError").classList.add("hidden");
    $("connectModal").classList.remove("hidden");
    $("inputBaseUrl").focus();
  }

  function closeModal() {
    $("connectModal").classList.add("hidden");
  }

  function isPhoneHosted() {
    return window.location.port === "8765" || window.location.hostname.endsWith(".trycloudflare.com");
  }

  async function pollAgentStatus() {
    if (!state.connected) return;
    try {
      const data = await api("/api/agent/status");
      $("agentPhaseTag").textContent = data.phase || "IDLE";
      if (data.usage?.summary) $("agentUsageTag").textContent = data.usage.summary;
      if (typeof data.isPausedByUser === "boolean" && data.isPausedByUser !== state.isPausedByUser) {
        state.isPausedByUser = data.isPausedByUser;
        updateDynamicLabels();
      }
      const plan = data.pendingPlan || [];
      const planCard = $("agentPlanCard");
      if (data.phase === "AWAITING_PLAN_APPROVAL" && plan.length) {
        $("agentPlanSteps").innerHTML = plan.map((s) => `<li>${escapeHtml(s)}</li>`).join("");
        planCard.classList.remove("hidden");
      } else {
        planCard.classList.add("hidden");
      }

      const hist = data.history || [];
      const feed = $("agentChatFeed");
      if (hist.length) {
        const rendered = hist.map((m) => `<div class="chat-msg ${m.role === "user" ? "user" : "assistant"}">${escapeHtml(m.text)}</div>`).join("");
        if (feed._lastHtml !== rendered) {
          feed._lastHtml = rendered;
          feed.innerHTML = rendered;
          feed.scrollTop = feed.scrollHeight;
        }
      }
    } catch (_) {}
  }

  function startWebMic() {
    const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRec) {
      showToast("Browser speech recognition unavailable; type your message or use the phone Mic button");
      return;
    }
    if (!state.connected) {
      showToast("Connect to a device first");
      return;
    }
    if (state.speechRec) {
      try { state.speechRec.stop(); } catch (_) {}
    }
    const rec = new SpeechRec();
    rec.lang = state.lang === "ar" ? "ar-EG" : "en-US";
    rec.interimResults = false;
    rec.maxAlternatives = 1;
    state.speechRec = rec;
    $("btnWebMic").textContent = "...";

    rec.onresult = async (ev) => {
      const spoken = ev.results?.[0]?.[0]?.transcript?.trim();
      if (spoken) {
        await sendAgentMessage(spoken);
      }
    };
    rec.onerror = (ev) => showToast(`Mic: ${ev.error}`);
    rec.onend = () => {
      $("btnWebMic").textContent = I18N[state.lang].webMicBtn;
    };
    rec.start();
  }

  async function sendAgentMessage(message) {
    if (!state.connected || !message.trim()) return;
    try {
      await api("/api/agent/chat", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ message: message.trim(), speakReply: true })
      });
      setTimeout(pollAgentStatus, 400);
    } catch (e) {
      showToast(e.message);
    }
  }

  function bindEvents() {
    $("btnLang").addEventListener("click", () => {
      state.lang = state.lang === "ar" ? "en" : "ar";
      localStorage.setItem("db_lang", state.lang);
      applyLang();
    });

    $("btnTheme").addEventListener("click", () => {
      state.theme = state.theme === "dark" ? "light" : "dark";
      localStorage.setItem("db_theme", state.theme);
      applyTheme();
    });

    $("btnConnectModal").addEventListener("click", openModal);
    $("btnEmptyConnect").addEventListener("click", openModal);
    $("btnCloseModal").addEventListener("click", closeModal);
    $("btnDisconnect").addEventListener("click", () => { disconnect(); closeModal(); });

    document.addEventListener("keydown", (ev) => {
      if (ev.key === "Escape" && !$("connectModal").classList.contains("hidden")) {
        closeModal();
      }
    });

    $("connectForm").addEventListener("submit", async (ev) => {
      ev.preventDefault();
      const errBox = $("connectError");
      errBox.classList.add("hidden");
      const btn = $("btnSubmitConnect");
      btn.disabled = true;
      try {
        await connectToDevice($("inputBaseUrl").value, $("inputToken").value);
        closeModal();
        showToast("Connected to Android device");
      } catch (e) {
        errBox.textContent = e.message;
        errBox.classList.remove("hidden");
      } finally {
        btn.disabled = false;
      }
    });

    // Tabs
    document.querySelectorAll(".tab").forEach((tab) => {
      tab.addEventListener("click", () => {
        const target = tab.getAttribute("data-tab");
        document.querySelectorAll(".tab").forEach((t) => {
          const active = t === tab;
          t.classList.toggle("active", active);
          t.setAttribute("aria-selected", active ? "true" : "false");
        });
        document.querySelectorAll(".tab-panel").forEach((p) => {
          p.classList.toggle("active", p.id === `panel-${target}`);
        });
      });
    });

    // Nav keys
    document.querySelectorAll(".key-btn").forEach((btn) => {
      btn.addEventListener("click", () => {
        const action = btn.getAttribute("data-key");
        if (!sendWsOrApi({ type: "key", action })) {
          api("/api/key", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ action }) }).catch(() => {});
        }
      });
    });

    // Text input
    $("textSendForm").addEventListener("submit", (ev) => {
      ev.preventDefault();
      const val = $("remoteTextInput").value;
      if (!val) return;
      if (!sendWsOrApi({ type: "text", text: val, submit: false })) {
        api("/api/text", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ text: val }) }).catch(() => {});
      }
      $("remoteTextInput").value = "";
    });

    $("btnSendEnter").addEventListener("click", () => {
      sendWsOrApi({ type: "key", action: "enter" });
    });

    // Stream toolbar
    $("btnCursorToggle").addEventListener("click", async () => {
      if (!state.connected) return;
      const next = !state.cursorEnabled;
      try {
        await api("/api/cursor/config", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ enabled: next }) });
        state.cursorEnabled = next;
        updateDynamicLabels();
        showToast(next ? "Visual cursor ON" : "Visual cursor OFF");
      } catch (e) {
        showToast(e.message);
      }
    });

    $("btnResumeControl").addEventListener("click", async () => {
      if (!state.connected) return;
      try {
        await api("/api/control/resume", { method: "POST" });
        state.isPausedByUser = false;
        updateDynamicLabels();
        showToast("Control resumed");
      } catch (e) {
        showToast(e.message);
      }
    });

    $("btnPauseStream").addEventListener("click", () => {
      state.streamPaused = !state.streamPaused;
      updateDynamicLabels();
    });

    $("btnScreenshot").addEventListener("click", async () => {
      try {
        const resp = await api("/api/screenshot?quality=92&scale=1.0");
        const blob = await resp.blob();
        const a = document.createElement("a");
        a.href = URL.createObjectURL(blob);
        a.download = `droidbridge_${Date.now()}.jpg`;
        a.click();
        URL.revokeObjectURL(a.href);
      } catch (e) {
        showToast(e.message);
      }
    });

    $("btnRecordToggle").addEventListener("click", () => toggleRecording());
    $("btnRecStart2").addEventListener("click", () => toggleRecording(true));
    $("btnRecStop2").addEventListener("click", () => toggleRecording(false));
    $("btnRefreshRecs").addEventListener("click", loadRecordings);

    $("btnOverlayToggle").addEventListener("click", async () => {
      state.showOverlay = !state.showOverlay;
      $("btnOverlayToggle").classList.toggle("btn-primary", state.showOverlay);
      if (state.showOverlay) await loadUiTree();
      else drawUiOverlay();
    });

    // Sliders
    function pushStreamConfig() {
      const fps = Number($("fpsRange").value);
      const quality = Number($("qualRange").value);
      const scale = Number($("scaleRange").value) / 100;
      $("fpsVal").textContent = String(fps);
      $("qualVal").textContent = String(quality);
      $("scaleVal").textContent = String(Math.round(scale * 100));
      sendWsOrApi({ type: "config", fps, quality, scale });
    }
    $("fpsRange").addEventListener("change", pushStreamConfig);
    $("qualRange").addEventListener("change", pushStreamConfig);
    $("scaleRange").addEventListener("change", pushStreamConfig);

    // Apps
    $("appSearch").addEventListener("input", renderApps);
    $("chkSystemApps").addEventListener("change", loadApps);
    $("btnRefreshApps").addEventListener("click", loadApps);

    // Settings tiles
    document.querySelectorAll("[data-setting]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        if (!state.connected) { showToast("Connect first"); return; }
        const screen = btn.getAttribute("data-setting");
        await api("/api/settings/open", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ screen }) });
        showToast(`Opened ${screen} settings`);
      });
    });

    $("openUrlForm").addEventListener("submit", async (ev) => {
      ev.preventDefault();
      if (!state.connected) return;
      const url = $("openUrlInput").value.trim();
      await api("/api/intent", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ url }) });
      showToast("URL opened on phone");
    });

    $("btnGetClip").addEventListener("click", async () => {
      if (!state.connected) return;
      const data = await api("/api/clipboard");
      $("clipboardInput").value = data.text || "";
      showToast("Read phone clipboard");
    });

    $("btnSetClip").addEventListener("click", async () => {
      if (!state.connected) return;
      await api("/api/clipboard", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ text: $("clipboardInput").value }) });
      showToast("Sent to phone clipboard");
    });

    $("btnLoadNotifs").addEventListener("click", async () => {
      if (!state.connected) return;
      const data = await api("/api/notifications");
      const list = data.notifications || [];
      $("notifsList").innerHTML = list.length
        ? list.map((n) => `<div class="list-row"><div class="list-row-main"><div class="list-row-title">${escapeHtml(n.title || n.packageName)}</div><div class="list-row-sub">${escapeHtml(n.text)}</div></div></div>`).join("")
        : `<div class="state-box">No active notifications (or Notification Access disabled in app).</div>`;
    });

    // UI Tree
    $("btnFetchTree").addEventListener("click", loadUiTree);
    $("uiFilter").addEventListener("input", renderUiTree);

    // Shell
    $("shellForm").addEventListener("submit", (ev) => {
      ev.preventDefault();
      const cmd = $("shellInput").value.trim();
      if (!cmd) return;
      $("shellInput").value = "";
      runShellCommand(cmd);
    });
    document.querySelectorAll("[data-cmd]").forEach((btn) => {
      btn.addEventListener("click", () => runShellCommand(btn.getAttribute("data-cmd")));
    });

    // Files
    $("btnLoadFiles").addEventListener("click", () => loadFiles($("filePathInput").value.trim() || "/sdcard"));
    $("btnFileUp").addEventListener("click", () => {
      const cur = $("filePathInput").value.trim();
      const parent = cur.replace(/\/[^/]+\/?$/, "") || "/";
      loadFiles(parent);
    });
    $("fileUploadInput").addEventListener("change", async (ev) => {
      const file = ev.target.files?.[0];
      if (!file || !state.connected) return;
      const dir = ($("filePathInput").value.trim() || "/sdcard").replace(/\/+$/, "");
      const dest = `${dir}/${file.name}`;
      try {
        await api(`/api/files/upload?path=${encodeURIComponent(dest)}`, {
          method: "POST",
          body: file
        });
        showToast(`Uploaded ${file.name}`);
        loadFiles(dir);
      } catch (e) {
        showToast(e.message);
      }
      ev.target.value = "";
    });

    // Voice & Smart Agent Controls
    $("btnWebMic").addEventListener("click", startWebMic);
    $("btnAgentStop").addEventListener("click", async () => {
      if (!state.connected) return;
      await api("/api/agent/stop", { method: "POST" }).catch(() => {});
      pollAgentStatus();
      showToast("Stopped");
    });
    $("btnAgentClear").addEventListener("click", async () => {
      if (!state.connected) return;
      await api("/api/agent/clear", { method: "POST" }).catch(() => {});
      $("agentChatFeed")._lastHtml = "";
      $("agentChatFeed").innerHTML = `<div class="state-box">${escapeHtml(I18N[state.lang].voiceEmptyHint)}</div>`;
    });
    $("btnApprovePlan").addEventListener("click", async () => {
      if (!state.connected) return;
      await api("/api/agent/approve", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ approved: true }) });
      pollAgentStatus();
    });
    $("btnRejectPlan").addEventListener("click", async () => {
      if (!state.connected) return;
      await api("/api/agent/approve", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ approved: false }) });
      pollAgentStatus();
    });
    $("agentChatForm").addEventListener("submit", async (ev) => {
      ev.preventDefault();
      const inp = $("agentChatInput");
      const val = inp.value.trim();
      if (!val) return;
      inp.value = "";
      await sendAgentMessage(val);
    });

    // AI & Logs
    $("btnCopyMcp").addEventListener("click", () => {
      navigator.clipboard.writeText($("mcpConfigBlock").textContent);
      showToast("MCP config copied");
    });
    $("btnCopyCurl").addEventListener("click", () => {
      navigator.clipboard.writeText($("curlConfigBlock").textContent);
      showToast("curl commands copied");
    });
    $("btnLoadLogs").addEventListener("click", async () => {
      if (!state.connected) return;
      const data = await api("/api/logs");
      const lines = (data.logs || []).map((l) => `[${l.timestamp}] ${l.source}/${l.action}: ${l.detail}`);
      $("auditLogOutput").textContent = lines.join("\n") || "No logs yet.";
    });
  }

  function init() {
    applyTheme();
    applyLang();
    bindCanvasControls();
    bindEvents();
    renderAiSnippets();

    // Auto-connect if URL has ?token= (e.g. scanned QR code or opened from Android app)
    const params = new URLSearchParams(window.location.search);
    const paramToken = params.get("token");
    const paramUrl = params.get("url");

    if (paramToken) {
      const targetUrl = paramUrl || window.location.origin;
      connectToDevice(targetUrl, paramToken).catch((e) => {
        showToast(e.message);
        openModal();
      });
    } else if (isPhoneHosted() && state.token) {
      connectToDevice(window.location.origin, state.token).catch(() => {});
    }
  }

  document.addEventListener("DOMContentLoaded", init);
})();
