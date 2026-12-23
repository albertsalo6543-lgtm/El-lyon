// El access token vive en sessionStorage (dura lo que la pestaña). El refresh token
// lo guarda el servidor en una cookie HttpOnly: este código nunca lo ve.
const sessionKeys = {
  access: "bible.access"
};

function readSession() {
  const accessToken = sessionStorage.getItem(sessionKeys.access);
  if (!accessToken) return null;
  return { accessToken };
}

function writeSession(auth) {
  sessionStorage.setItem(sessionKeys.access, auth.accessToken);
}

function clearSession() {
  sessionStorage.removeItem(sessionKeys.access);
  sessionStorage.removeItem("bible.refresh");
}

let refreshing = null;

async function refreshSession() {
  // Evita varias renovaciones simultáneas: la cookie rota en cada uso.
  if (refreshing) return refreshing;
  refreshing = (async () => {
    try {
      const response = await fetch("/api/admin/auth/refresh", {
        method: "POST",
        credentials: "same-origin",
        headers: { "Content-Type": "application/json" },
        body: "{}"
      });
      if (!response.ok) {
        clearSession();
        return null;
      }
      const auth = await response.json();
      writeSession(auth);
      return auth;
    } catch {
      return null;
    } finally {
      setTimeout(() => { refreshing = null; }, 0);
    }
  })();
  return refreshing;
}

const api = {
  async request(path, options = {}) {
    const headers = new Headers(options.headers || {});
    const current = readSession();
    if (current && !options.anonymous) headers.set("Authorization", "Bearer " + current.accessToken);
    let body = options.body;
    if (options.json !== undefined) {
      headers.set("Content-Type", "application/json");
      body = JSON.stringify(options.json);
    }
    const response = await fetch(path, { method: options.method || "GET", headers, body, credentials: "same-origin" });
    if (response.status === 401 && current && !options.retried && !options.anonymous) {
      const refreshed = await refreshSession();
      if (refreshed) return this.request(path, { ...options, retried: true });
      clearSession();
      showLogin();
      throw new Error(t("idle"));
    }
    if (!response.ok) {
      let data = {};
      try { data = await response.json(); } catch { /* not json */ }
      if (response.status === 403 && data.code === "password_change_required" && typeof requirePasswordChange === "function") {
        requirePasswordChange();
      }
      const message = data.error || (Array.isArray(data.errors) ? data.errors.join("\n") : response.statusText);
      const error = new Error(message || "Error");
      error.status = response.status;
      error.data = data;
      throw error;
    }
    if (options.raw || response.status === 204) return response;
    const type = response.headers.get("content-type") || "";
    if (type.includes("json")) return response.json();
    return response;
  },
  get(path) { return this.request(path); },
  post(path, json) { return this.request(path, { method: "POST", json }); },
  put(path, json) { return this.request(path, { method: "PUT", json }); },
  del(path) { return this.request(path, { method: "DELETE" }); }
};
