/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

(function () {
    "use strict";

    /* ---------------- Global Error Banner ---------------- */

    function getErrorBanner() {
        return document.getElementById("app-error-banner");
    }

    function extractErrorText(xhr) {
        if (!xhr) {
            return "An unexpected error occurred.";
        }
        const status = xhr.status;
        const raw = (xhr.responseText || "").trim();
        if (raw) {
            // Try JSON { error: "..." }
            if (raw.startsWith("{")) {
                try {
                    const parsed = JSON.parse(raw);
                    if (parsed && typeof parsed.error === "string" && parsed.error.trim()) {
                        return parsed.error.trim();
                    }
                } catch (_) {
                    // Fall through to text extraction
                }
            }
            // If HTML snippet (e.g. <div class="alert-error">...</div>), extract clean text
            if (raw.startsWith("<")) {
                const doc = new DOMParser().parseFromString(raw, "text/html");
                const alertEl = doc.querySelector(".alert-error") || doc.body;
                const extracted = alertEl ? (alertEl.textContent || "").trim().replace(/\s+/g, " ") : "";
                if (extracted && extracted.length <= 240) {
                    return extracted;
                }
            } else if (raw.length <= 240) {
                return raw;
            }
        }
        if (status === 403) {
            return "You do not have permission to perform this action.";
        }
        if (status === 404) {
            return "The requested item could not be found.";
        }
        if (status >= 500) {
            return "Unexpected server error (HTTP " + status + "). Please try again.";
        }
        return "Request failed (HTTP " + status + ").";
    }

    function showAppError(title, message) {
        const banner = getErrorBanner();
        if (!banner) {
            return;
        }
        const titleEl = banner.querySelector(".app-error-banner-title");
        const msgEl = banner.querySelector(".app-error-banner-message");
        if (titleEl) {
            titleEl.textContent = title || "Something went wrong";
        }
        if (msgEl) {
            msgEl.textContent = message || "Please try again.";
        }
        banner.hidden = false;
    }

    function hideAppError() {
        const banner = getErrorBanner();
        if (banner) {
            banner.hidden = true;
        }
    }

    window.forkedShowError = showAppError;
    window.forkedHideError = hideAppError;

    /* ---------------- Custom Confirmation Modal ---------------- */

    let activeConfirmResolver = null;
    let previousFocusEl = null;

    function getConfirmModal() {
        return document.getElementById("confirm-modal");
    }

    function closeConfirmModal(confirmed) {
        const modal = getConfirmModal();
        if (!modal || modal.hidden) {
            return;
        }
        modal.hidden = true;
        const resolver = activeConfirmResolver;
        activeConfirmResolver = null;
        if (previousFocusEl && typeof previousFocusEl.focus === "function") {
            previousFocusEl.focus();
        }
        previousFocusEl = null;
        if (resolver) {
            resolver(Boolean(confirmed));
        }
    }

    function openConfirmModal(options) {
        const modal = getConfirmModal();
        if (!modal) {
            return Promise.resolve(false);
        }
        if (activeConfirmResolver) {
            closeConfirmModal(false);
        }

        const opts = options || {};
        const message = opts.message || "Are you sure?";
        const danger = Boolean(opts.danger);
        const title = opts.title || (danger ? "Confirm deletion" : "Confirm action");
        const confirmLabel = opts.confirmLabel || (danger ? "Delete" : "Confirm");
        const cancelLabel = opts.cancelLabel || "Cancel";

        const titleEl = modal.querySelector("#confirm-modal-title");
        const msgEl = modal.querySelector("#confirm-modal-message");
        const okBtn = modal.querySelector("[data-confirm-ok]");
        const cancelBtn = modal.querySelector("[data-confirm-cancel]");
        const card = modal.querySelector(".confirm-modal");

        if (titleEl) {
            titleEl.textContent = title;
        }
        if (msgEl) {
            msgEl.textContent = message;
        }
        if (okBtn) {
            okBtn.textContent = confirmLabel;
            okBtn.classList.toggle("btn-danger-solid", danger);
            okBtn.classList.toggle("btn-primary", !danger);
        }
        if (cancelBtn) {
            cancelBtn.textContent = cancelLabel;
        }
        if (card) {
            card.classList.toggle("is-danger", danger);
        }

        previousFocusEl = document.activeElement;
        modal.hidden = false;

        // Focus cancel button by default on destructive actions for safety, otherwise confirm
        const focusTarget = danger ? cancelBtn : okBtn;
        if (focusTarget) {
            focusTarget.focus();
        }

        return new Promise((resolve) => {
            activeConfirmResolver = resolve;
        });
    }

    window.forkedConfirm = openConfirmModal;

    /* ---------------- Event Wiring ---------------- */

    document.addEventListener("click", (e) => {
        if (e.target.closest(".app-error-banner-close")) {
            hideAppError();
            return;
        }

        const modal = getConfirmModal();
        if (!modal || modal.hidden) {
            return;
        }
        if (e.target.closest("[data-confirm-ok]")) {
            closeConfirmModal(true);
            return;
        }
        if (e.target.closest("[data-confirm-cancel]") || e.target === modal) {
            closeConfirmModal(false);
        }
    });

    document.addEventListener("keydown", (e) => {
        const modal = getConfirmModal();
        if (modal && !modal.hidden) {
            if (e.key === "Escape") {
                e.preventDefault();
                closeConfirmModal(false);
                return;
            }
            if (e.key === "Tab") {
                const focusables = modal.querySelectorAll(
                    'button:not([disabled]), [href], input:not([disabled]), [tabindex]:not([tabindex="-1"])'
                );
                if (focusables.length > 0) {
                    const first = focusables[0];
                    const last = focusables[focusables.length - 1];
                    if (e.shiftKey && document.activeElement === first) {
                        e.preventDefault();
                        last.focus();
                    } else if (!e.shiftKey && document.activeElement === last) {
                        e.preventDefault();
                        first.focus();
                    }
                }
            }
            return;
        }

        if (e.key === "Escape") {
            const banner = getErrorBanner();
            if (banner && !banner.hidden) {
                hideAppError();
            }
        }
    });

    // Intercept HTMX hx-confirm dialogs with our custom notebook modal
    document.addEventListener("htmx:confirm", (e) => {
        if (!e.detail || !e.detail.question) {
            return;
        }
        e.preventDefault();
        const trigger = e.detail.elt;
        const isDanger = Boolean(
            trigger && (
                trigger.hasAttribute("hx-delete")
                || trigger.classList.contains("btn-danger")
                || trigger.dataset.confirmDanger === "true"
            )
        ) || /^delete\b|^remove\b/i.test(e.detail.question.trim());

        const title = (trigger && trigger.dataset.confirmTitle) || (isDanger ? "Delete recipe" : "Confirm");
        const confirmLabel = (trigger && trigger.dataset.confirmLabel) || (isDanger ? "Delete" : "Confirm");

        openConfirmModal({
            title,
            message: e.detail.question,
            confirmLabel,
            danger: isDanger
        }).then((confirmed) => {
            if (confirmed) {
                e.detail.issueRequest(true);
            }
        });
    });

    // Surface non-swapped HTMX HTTP errors (e.g. 500, 403, 404) without wiping form state
    document.addEventListener("htmx:responseError", (e) => {
        const xhr = e.detail ? e.detail.xhr : null;
        const status = xhr ? xhr.status : 0;
        const message = extractErrorText(xhr);
        const title = status >= 500
            ? "Server error (" + status + ")"
            : (status > 0 ? "Request failed (" + status + ")" : "Request failed");
        showAppError(title, message);
    });

    document.addEventListener("htmx:sendError", () => {
        showAppError("Connection error", "Could not reach the server. Check your connection and try again.");
    });

    document.addEventListener("htmx:afterRequest", (e) => {
        const xhr = e.detail ? e.detail.xhr : null;
        if (xhr && xhr.status >= 200 && xhr.status < 400) {
            hideAppError();
        }
    });

    // When a 422 validation error swaps into a long form, scroll the inline alert into view
    document.addEventListener("htmx:afterSettle", () => {
        const inlineAlert = document.querySelector("#notebook-shell .alert-error");
        if (inlineAlert && typeof inlineAlert.scrollIntoView === "function") {
            const rect = inlineAlert.getBoundingClientRect();
            if (rect.top < 0 || rect.bottom > window.innerHeight) {
                inlineAlert.scrollIntoView({ behavior: "smooth", block: "center" });
            }
        }
    });
})();
