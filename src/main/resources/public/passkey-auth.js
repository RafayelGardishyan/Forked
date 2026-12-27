/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

/**
 * Browser WebAuthn (Passkey) and Account API management client for initial owner setup,
 * passkey sign-in, registering additional device passkeys, toggling public API read access,
 * and generating/revoking personal API tokens.
 */
(function () {
    "use strict";

    function b64UrlToBytes(b64url) {
        const pad = b64url.length % 4 === 0 ? "" : "=".repeat(4 - (b64url.length % 4));
        const base64 = b64url.replace(/-/g, "+").replace(/_/g, "/") + pad;
        const binary = atob(base64);
        const bytes = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) {
            bytes[i] = binary.charCodeAt(i);
        }
        return bytes;
    }

    function bytesToB64Url(buffer) {
        const bytes = new Uint8Array(buffer);
        let binary = "";
        for (let i = 0; i < bytes.length; i++) {
            binary += String.fromCharCode(bytes[i]);
        }
        return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
    }

    let bannerTimer = null;

    function hideBanner() {
        const banner = document.getElementById("auth-banner");
        if (banner) {
            banner.hidden = true;
        }
        if (bannerTimer) {
            clearTimeout(bannerTimer);
            bannerTimer = null;
        }
    }

    function showBanner(title, msg, isError) {
        const banner = document.getElementById("auth-banner");
        const titleEl = document.getElementById("auth-banner-title");
        const msgEl = document.getElementById("auth-banner-message");
        if (!banner || !titleEl || !msgEl) {
            return false;
        }
        banner.setAttribute("role", isError ? "alert" : "status");
        titleEl.textContent = title;
        msgEl.textContent = msg;
        banner.hidden = false;
        if (bannerTimer) {
            clearTimeout(bannerTimer);
        }
        bannerTimer = setTimeout(hideBanner, isError ? 6500 : 4500);
        return true;
    }

    function showError(msg) {
        const err = document.getElementById("auth-error");
        const status = document.getElementById("auth-status");
        if (status) {
            status.hidden = true;
        }
        if (err) {
            err.textContent = msg;
            err.hidden = false;
        }
    }

    function showStatus(msg) {
        const err = document.getElementById("auth-error");
        const status = document.getElementById("auth-status");
        if (err) {
            err.hidden = true;
        }
        if (status) {
            status.textContent = msg;
            status.hidden = false;
        }
    }

    async function requestJson(url, method, body) {
        const opts = {
            method: method,
            headers: {
                "Accept": "application/json"
            }
        };
        if (body !== undefined) {
            opts.headers["Content-Type"] = "application/json";
            opts.body = JSON.stringify(body);
        }
        const res = await fetch(url, opts);
        if (res.status === 204) {
            return {};
        }
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
            throw new Error(data.error || "Request failed (" + res.status + ")");
        }
        return data;
    }

    async function postJson(url, body) {
        return requestJson(url, "POST", body || {});
    }

    async function handleRegister(form) {
        if (!window.PublicKeyCredential || !navigator.credentials) {
            showError("This browser does not support WebAuthn passkeys.");
            return;
        }
        const usernameInput = form.querySelector('input[name="username"]');
        const labelInput = form.querySelector('input[name="label"]');
        const username = usernameInput ? usernameInput.value.trim() : "";
        const label = labelInput ? labelInput.value.trim() : "";

        try {
            showStatus("Waiting for your passkey authenticator...");
            const optRes = await postJson("/auth/register/options", {
                username: username,
                displayName: username,
                label: label
            });

            const pk = optRes.publicKey;
            const creationOptions = {
                challenge: b64UrlToBytes(pk.challenge),
                rp: pk.rp,
                user: {
                    id: b64UrlToBytes(pk.user.id),
                    name: pk.user.name,
                    displayName: pk.user.displayName
                },
                pubKeyCredParams: pk.pubKeyCredParams,
                timeout: pk.timeout || 60000,
                attestation: pk.attestation || "none",
                authenticatorSelection: pk.authenticatorSelection,
                excludeCredentials: (pk.excludeCredentials || []).map((c) => ({
                    type: c.type,
                    id: b64UrlToBytes(c.id)
                }))
            };

            const credential = await navigator.credentials.create({ publicKey: creationOptions });
            if (!credential) {
                throw new Error("No passkey was created.");
            }

            showStatus("Verifying passkey...");
            const verifyRes = await postJson("/auth/register/verify", {
                challengeId: optRes.challengeId,
                clientDataJSON: bytesToB64Url(credential.response.clientDataJSON),
                attestationObject: bytesToB64Url(credential.response.attestationObject),
                label: label
            });

            const loginBtn = document.getElementById("passkey-login-btn");
            const customRedirect = loginBtn ? loginBtn.getAttribute("data-redirect-after-login") : null;
            const safeRedirect = customRedirect && customRedirect.startsWith("/oauth/authorize")
                ? customRedirect
                : (verifyRes.redirect || "/");
            window.location.href = safeRedirect;
        } catch (err) {
            showError(err && err.message ? err.message : "Passkey registration cancelled.");
        }
    }

    async function handleLogin() {
        if (!window.PublicKeyCredential || !navigator.credentials) {
            showError("This browser does not support WebAuthn passkeys.");
            return;
        }
        try {
            showStatus("Waiting for your passkey...");
            const optRes = await postJson("/auth/login/options", {});
            const pk = optRes.publicKey;
            const requestOptions = {
                challenge: b64UrlToBytes(pk.challenge),
                rpId: pk.rpId,
                timeout: pk.timeout || 60000,
                userVerification: pk.userVerification || "preferred",
                allowCredentials: (pk.allowCredentials || []).map((c) => ({
                    type: c.type,
                    id: b64UrlToBytes(c.id)
                }))
            };

            const assertion = await navigator.credentials.get({ publicKey: requestOptions });
            if (!assertion) {
                throw new Error("Passkey sign-in was cancelled.");
            }

            showStatus("Verifying passkey...");
            const verifyRes = await postJson("/auth/login/verify", {
                challengeId: optRes.challengeId,
                credentialId: bytesToB64Url(assertion.rawId),
                clientDataJSON: bytesToB64Url(assertion.response.clientDataJSON),
                authenticatorData: bytesToB64Url(assertion.response.authenticatorData),
                signature: bytesToB64Url(assertion.response.signature),
                userHandle: assertion.response.userHandle ? bytesToB64Url(assertion.response.userHandle) : null
            });

            const loginBtn = document.getElementById("passkey-login-btn");
            const customRedirect = loginBtn ? loginBtn.getAttribute("data-redirect-after-login") : null;
            const safeRedirect = customRedirect && customRedirect.startsWith("/oauth/authorize")
                ? customRedirect
                : (verifyRes.redirect || "/");
            window.location.href = safeRedirect;
        } catch (err) {
            showError(err && err.message ? err.message : "Passkey sign-in failed.");
        }
    }

    function updatePublicReadDesc(enabled) {
        const desc = document.getElementById("api-public-read-desc");
        if (!desc) {
            return;
        }
        desc.textContent = enabled
            ? "Public read: anyone can read recipes; writes require a token."
            : "Private (default): a Bearer token is required for all recipe API requests.";
    }

    function updateMcpEnabledUi(enabled) {
        const desc = document.getElementById("api-mcp-enabled-desc");
        if (desc) {
            desc.textContent = enabled
                ? "Enabled at /mcp. Uses Passkey login or a Bearer token."
                : "Off (default): /mcp is disabled.";
        }
        const endpointNote = document.getElementById("api-mcp-endpoint-note");
        if (endpointNote) {
            endpointNote.hidden = !enabled;
        }
    }

    async function handleMcpEnabledToggle(checkbox) {
        const target = checkbox.checked;
        checkbox.disabled = true;
        try {
            const res = await requestJson("/auth/api/settings", "PUT", { mcpEnabled: target });
            checkbox.checked = Boolean(res.mcpEnabled);
            updateMcpEnabledUi(checkbox.checked);
            showBanner(
                "MCP Server Updated",
                checkbox.checked
                    ? "Built-in MCP server enabled at /mcp."
                    : "Built-in MCP server disabled.",
                false
            );
        } catch (err) {
            checkbox.checked = !target;
            showBanner("Could not update MCP setting", err && err.message ? err.message : "Request failed.", true);
        } finally {
            checkbox.disabled = false;
        }
    }

    async function handlePublicReadToggle(checkbox) {
        const target = checkbox.checked;
        checkbox.disabled = true;
        try {
            const res = await requestJson("/auth/api/settings", "PUT", { publicRead: target });
            checkbox.checked = Boolean(res.publicRead);
            updatePublicReadDesc(checkbox.checked);
            showBanner(
                "API Access Updated",
                checkbox.checked
                    ? "Public API read access enabled."
                    : "API access set to private.",
                false
            );
        } catch (err) {
            checkbox.checked = !target;
            showBanner("Could not update API settings", err && err.message ? err.message : "Request failed.", true);
        } finally {
            checkbox.disabled = false;
        }
    }

    function appendTokenRow(created) {
        const list = document.getElementById("api-token-list");
        if (!list) {
            return;
        }
        const emptyRow = document.getElementById("api-token-empty");
        if (emptyRow) {
            emptyRow.remove();
        }
        const li = document.createElement("li");
        li.className = "ingredient-item api-token-item";
        li.setAttribute("data-token-row", String(created.id));

        const meta = document.createElement("div");
        meta.className = "api-token-meta";

        const labelEl = document.createElement("span");
        labelEl.className = "api-token-label";
        labelEl.textContent = created.label;

        const subEl = document.createElement("span");
        subEl.className = "api-token-sub";
        const codeEl = document.createElement("code");
        codeEl.textContent = created.prefix + "\u2026";
        const dateEl = document.createElement("span");
        const datePart = created.createdAt ? created.createdAt.slice(0, 10) : "";
        dateEl.textContent = "Created " + datePart;
        subEl.appendChild(codeEl);
        subEl.appendChild(dateEl);

        meta.appendChild(labelEl);
        meta.appendChild(subEl);

        const revokeBtn = document.createElement("button");
        revokeBtn.type = "button";
        revokeBtn.className = "btn btn-sm btn-danger";
        revokeBtn.setAttribute("data-revoke-token-id", String(created.id));
        revokeBtn.textContent = "Revoke";

        li.appendChild(meta);
        li.appendChild(revokeBtn);
        list.prepend(li);
    }

    function ensureEmptyTokenState() {
        const list = document.getElementById("api-token-list");
        if (!list || list.querySelector(".api-token-item")) {
            return;
        }
        const li = document.createElement("li");
        li.className = "ingredient-item api-token-empty";
        li.id = "api-token-empty";
        const span = document.createElement("span");
        span.className = "muted-note";
        span.textContent = "No API tokens created yet.";
        li.appendChild(span);
        list.appendChild(li);
    }

    function openTokenModal(rawToken) {
        const modal = document.getElementById("api-token-modal");
        const valueEl = document.getElementById("api-token-value");
        const copyBtn = document.getElementById("api-token-copy-btn");
        if (valueEl) {
            valueEl.textContent = rawToken;
        }
        if (copyBtn) {
            setCopyButtonCopied(copyBtn, false);
        }
        if (modal) {
            modal.hidden = false;
            const closeBtn = document.getElementById("api-token-modal-close");
            if (closeBtn) {
                closeBtn.focus();
            }
        }
    }

    function closeTokenModal() {
        const modal = document.getElementById("api-token-modal");
        const valueEl = document.getElementById("api-token-value");
        if (modal) {
            modal.hidden = true;
        }
        if (valueEl) {
            valueEl.textContent = "";
        }
    }

    function setCopyButtonCopied(copyBtn, copied) {
        const copyIcon = copyBtn.querySelector(".icon-copy");
        const checkIcon = copyBtn.querySelector(".icon-check");
        if (copyIcon) {
            copyIcon.hidden = copied;
        }
        if (checkIcon) {
            checkIcon.hidden = !copied;
        }
        copyBtn.setAttribute("aria-label", copied ? "Copied" : "Copy token");
        copyBtn.setAttribute("title", copied ? "Copied" : "Copy token");
        copyBtn.classList.toggle("is-copied", copied);
    }

    async function handleCreateToken(form) {
        const labelInput = form.querySelector('input[name="label"]');
        const submitBtn = document.getElementById("api-token-create-btn");
        const label = labelInput ? labelInput.value.trim() : "";
        if (submitBtn) {
            submitBtn.disabled = true;
        }
        try {
            const created = await postJson("/auth/api/tokens", { label: label });
            if (labelInput) {
                labelInput.value = "";
            }
            appendTokenRow(created);
            openTokenModal(created.token);
        } catch (err) {
            showBanner("Could not generate API token", err && err.message ? err.message : "Request failed.", true);
        } finally {
            if (submitBtn) {
                submitBtn.disabled = false;
            }
        }
    }

    async function handleRevokeToken(button) {
        const tokenId = button.getAttribute("data-revoke-token-id");
        if (!tokenId) {
            return;
        }
        button.disabled = true;
        try {
            await requestJson("/auth/api/tokens/" + encodeURIComponent(tokenId), "DELETE");
            const row = button.closest("[data-token-row]");
            if (row) {
                row.remove();
            }
            ensureEmptyTokenState();
            showBanner("API Token Revoked", "The token can no longer authenticate requests.", false);
        } catch (err) {
            button.disabled = false;
            showBanner("Could not revoke API token", err && err.message ? err.message : "Request failed.", true);
        }
    }

    document.addEventListener("DOMContentLoaded", () => {
        const bannerClose = document.getElementById("auth-banner-close");
        if (bannerClose) {
            bannerClose.addEventListener("click", hideBanner);
        }
        const regForm = document.getElementById("passkey-register-form");
        if (regForm) {
            regForm.addEventListener("submit", (e) => {
                e.preventDefault();
                handleRegister(regForm);
            });
        }
        const loginBtn = document.getElementById("passkey-login-btn");
        if (loginBtn) {
            loginBtn.addEventListener("click", handleLogin);
        }
        const publicReadToggle = document.getElementById("api-public-read-toggle");
        if (publicReadToggle) {
            publicReadToggle.addEventListener("change", () => handlePublicReadToggle(publicReadToggle));
        }
        const mcpEnabledToggle = document.getElementById("api-mcp-enabled-toggle");
        if (mcpEnabledToggle) {
            mcpEnabledToggle.addEventListener("change", () => handleMcpEnabledToggle(mcpEnabledToggle));
        }
        const tokenForm = document.getElementById("api-token-create-form");
        if (tokenForm) {
            tokenForm.addEventListener("submit", (e) => {
                e.preventDefault();
                handleCreateToken(tokenForm);
            });
        }
        const tokenList = document.getElementById("api-token-list");
        if (tokenList) {
            tokenList.addEventListener("click", (e) => {
                const btn = e.target.closest("[data-revoke-token-id]");
                if (btn) {
                    handleRevokeToken(btn);
                }
            });
        }
        const copyBtn = document.getElementById("api-token-copy-btn");
        if (copyBtn) {
            copyBtn.addEventListener("click", async () => {
                const valueEl = document.getElementById("api-token-value");
                if (!valueEl || !valueEl.textContent) {
                    return;
                }
                try {
                    await navigator.clipboard.writeText(valueEl.textContent);
                    setCopyButtonCopied(copyBtn, true);
                    setTimeout(() => setCopyButtonCopied(copyBtn, false), 1800);
                } catch (_) {
                    showBanner("Copy failed", "Select and copy the token manually.", true);
                }
            });
        }
        const modal = document.getElementById("api-token-modal");
        const modalClose = document.getElementById("api-token-modal-close");
        if (modalClose) {
            modalClose.addEventListener("click", closeTokenModal);
        }
        if (modal) {
            modal.addEventListener("click", (e) => {
                if (e.target === modal) {
                    closeTokenModal();
                }
            });
            document.addEventListener("keydown", (e) => {
                if (e.key === "Escape" && !modal.hidden) {
                    closeTokenModal();
                }
            });
        }
    });
})();
