import { useCallback, useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router";

import { App } from "./App";
import { browserSession } from "./auth-session";
import { clearAuthState, completeLogin, endLogin, getOidcConfigurationError, millisecondsUntilRefresh, OidcSession, refreshLogin, restoreLogin, saveSession, startLogin } from "./oidc";
import "./themes/theme-light.css";
import "./themes/theme-dark.css";
import "./styles.css";

export const INACTIVITY_LOGOUT_MESSAGE = "You were automatically logged out due to inactivity.";

function AuthenticationGate() {
  const [testSession] = useState(browserSession);
  const [oidcSession, setOidcSession] = useState<OidcSession | null>(null);
  const [status, setStatus] = useState(testSession ? "authenticated" : "loading");
  const [error, setError] = useState("");
  const configurationError = getOidcConfigurationError();

  useEffect(() => {
    if (testSession) return;
    let active = true;
    const restore = async () => {
      if (configurationError) {
        setError(configurationError);
        setStatus("signed-out");
        return;
      }
      if (window.location.pathname === "/callback") {
        try {
          const result = await completeLogin(new URL(window.location.href));
          if (!active) return;
          saveSession(result);
          window.history.replaceState(null, "", "/");
          setOidcSession(result);
          setStatus("authenticated");
        } catch (reason) {
          if (!active) return;
          clearAuthState();
          window.history.replaceState(null, "", "/");
          setError(reason instanceof Error ? reason.message : "Sign-in failed. Please try again.");
          setStatus("signed-out");
        }
        return;
      }
      try {
        const result = await restoreLogin();
        if (!active) return;
        if (result) {
          setOidcSession(result);
          setStatus("authenticated");
        } else {
          setStatus("signed-out");
        }
      } catch {
        if (!active) return;
        clearAuthState();
        setError("Your session could not be restored. Sign in again.");
        setStatus("signed-out");
      }
    };
    void restore();
    return () => { active = false; };
  }, [configurationError, testSession]);

  // Latest session, readable from the API client without re-creating it on every refresh.
  const sessionRef = useRef<OidcSession | null>(null);
  sessionRef.current = oidcSession;
  const refreshInFlight = useRef<Promise<OidcSession> | null>(null);

  // Single-flight refresh shared by the timer and by API calls that receive a 401.
  const refreshNow = useCallback((): Promise<OidcSession> => {
    if (refreshInFlight.current) return refreshInFlight.current;
    const current = sessionRef.current;
    if (!current?.refreshToken) return Promise.reject(new Error("No refresh token"));
    const pending = refreshLogin(current.refreshToken).then((session) => {
      saveSession(session);
      sessionRef.current = session;
      setOidcSession(session);
      return session;
    }).finally(() => {
      refreshInFlight.current = null;
    });
    refreshInFlight.current = pending;
    return pending;
  }, []);

  useEffect(() => {
    if (!oidcSession) return;
    const timeout = window.setTimeout(() => {
      refreshNow().catch(() => expireSession());
    }, millisecondsUntilRefresh(oidcSession.expiresAt, Date.now(), oidcSession.refreshToken ? 30_000 : 0));
    return () => window.clearTimeout(timeout);
  }, [oidcSession, refreshNow]);

  function expireSession() {
    // Keep local recordings: they live in IndexedDB and resume after sign-in.
    setOidcSession(null);
    setStatus("signed-out");
    setError(INACTIVITY_LOGOUT_MESSAGE);
    clearAuthState();
  }

  function signOut() {
    setOidcSession(null);
    setStatus("signed-out");
    setError("");
    endLogin();
  }

  if (status === "loading") {
    return <main className="auth-screen"><p role="status">Completing sign-in…</p></main>;
  }
  if (testSession) return <App session={testSession} />;
  if (oidcSession) {
    const session = {
      ...oidcSession.session,
      onLogout: () => signOut(),
      onSessionExpired: () => expireSession(),
      refreshAccessToken: () => refreshNow().then((next) => next.session.accessToken ?? null),
    };
    return <App session={session} />;
  }
  return <main className="auth-screen">
    <section className="auth-card">
      <p className="eyebrow">Muninn</p>
      <h1>Sign in to continue</h1>
      <p>Your recordings are available after you sign in.</p>
      {error && <p className="auth-error" role="alert">{error}</p>}
      <button disabled={Boolean(configurationError)} onClick={() => {
        setError("");
        void startLogin().catch((reason: unknown) => {
          setError(reason instanceof Error ? reason.message : "Sign-in could not be started.");
        });
      }} type="button">Sign in</button>
    </section>
  </main>;
}

createRoot(document.getElementById("root")!).render(
  <BrowserRouter>
    <AuthenticationGate />
  </BrowserRouter>,
);
