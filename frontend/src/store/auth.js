import { create } from "zustand";
import { api, setUnauthorizedHandler, getToken, setToken, clearToken } from "../lib/api.js";
import { setAuthRef, useFriends } from "./friends.js";

const useAuth = create((set, get) => ({
  user: null,
  status: "booting",
  setupAvatar: false,

  async init() {
    setUnauthorizedHandler(() => {
      clearToken();
      if (get().status === "authed") {
        useFriends.getState().reset();
        set({ user: null, status: "guest", setupAvatar: false });
      }
    });
    if (!getToken()) {
      set({ status: "guest" });
      return;
    }
    try {
      const me = await api("/auth/me");
      set({ user: me, status: "authed" });
    } catch {
      clearToken();
      set({ status: "guest" });
    }
  },

  async login(userEmail, password, setupAvatar = false) {
    const res = await api("/auth/login", {
      method: "POST",
      body: { userEmail, password },
    });
    setToken(res.accessToken);
    set({ user: res.user, status: "authed", setupAvatar });
  },

  async register(payload) {

    await api("/auth/register", { method: "POST", body: payload });
  },

  async logout({ revoked = false } = {}) {
    const token = getToken();
    if (!revoked && token) {
      try {
        await api("/auth/logout", { method: "POST" });
      } catch (error) {
        if (error.status !== 401) throw error;
      }
    }
    if (getToken() === token || !getToken()) get().clearSession();
  },

  clearSession() {
    clearToken();
    useFriends.getState().reset();
    set({ user: null, status: "guest", setupAvatar: false });
  },
}));

setAuthRef(useAuth);

export { useAuth };
