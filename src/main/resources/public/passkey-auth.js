/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 * Copyright (C) 2026 Rafayel Gardishyan
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

/**
 * Browser WebAuthn (Passkey) client for initial owner setup, passkey sign-in,
 * and registering additional device passkeys on the hidden login page.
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

    async function postJson(url, body) {
        const res = await fetch(url, {
            method: "POST",
            headers: {
                "Content-Type": "application/json",
                "Accept": "application/json"
            },
            body: JSON.stringify(body || {})
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
            throw new Error(data.error || "Request failed (" + res.status + ")");
        }
        return data;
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

            window.location.href = verifyRes.redirect || "/";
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

            window.location.href = verifyRes.redirect || "/";
        } catch (err) {
            showError(err && err.message ? err.message : "Passkey sign-in failed.");
        }
    }

    document.addEventListener("DOMContentLoaded", () => {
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
    });
})();
