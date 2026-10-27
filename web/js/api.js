export class ApiError extends Error {
  constructor(status, message) {
    super(message || (status ? `HTTP ${status}` : "Network error"));
    this.status = status;
  }
}

export function normalizeServer(value) {
  let s = (value || "").trim();
  if (!s) return "";
  if (!/^https?:\/\//i.test(s)) s = `https://${s}`;
  return s.replace(/\/+$/, "");
}

export function errorText(e) {
  if (e?.status === 401) return "Invalid API key";
  if (e?.status === 0) return "Can't reach the server";
  return e?.message || "Something went wrong";
}

export class Api {
  constructor(server, key) {
    this.base = `${normalizeServer(server)}/v1`;
    this.key = key;
  }

  async request(path, { method = "GET", body } = {}) {
    const headers = { "X-Auth-Token": this.key };
    if (body) headers["Content-Type"] = "application/json";
    let res;
    try {
      res = await fetch(this.base + path, {
        method,
        headers,
        body: body ? JSON.stringify(body) : undefined,
        cache: "no-store",
      });
    } catch {
      throw new ApiError(0, "Can't reach the server");
    }
    if (!res.ok) {
      let message = "";
      try {
        message = (await res.json()).error_message;
      } catch {}
      throw new ApiError(res.status, message);
    }
    return res.status === 204 ? null : res.json();
  }

  me() {
    return this.request("/me");
  }

  categories() {
    return this.request("/categories?counts=true");
  }

  feeds() {
    return this.request("/feeds");
  }

  counters() {
    return this.request("/feeds/counters");
  }

  icon(id) {
    return this.request(`/icons/${id}`);
  }

  entries(path, params) {
    return this.request(`${path}?${params}`);
  }

  setStatus(ids, status) {
    return this.request("/entries", { method: "PUT", body: { entry_ids: ids, status } });
  }
}
