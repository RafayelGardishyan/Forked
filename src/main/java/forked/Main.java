/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import forked.security.AccessControl;
import forked.security.PasskeyService;
import lombok.extern.slf4j.Slf4j;

/**
 * Application entry point for the self-hosted recipe notebook.
 * Configures the HTTP server, hidden passkey login path, and graceful shutdown hooks.
 */
@Slf4j
public class Main {
    public static void main(String[] args) {
        int port = JavalinApp.parseEnvPort("PORT", 8080);
        Integer editorPort = AccessControl.parseOptionalEditorPort();
        AccessControl accessControl = AccessControl.fromEnv();
        if (accessControl.isDemoMode()) {
            DemoMode.seedAndScheduleReset();
        }
        var app = accessControl.isSplitPortMode()
                ? JavalinApp.create(accessControl, new PasskeyService(), port, editorPort).start()
                : JavalinApp.create(accessControl, new PasskeyService()).start(port);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutting down recipe notebook...");
            DemoMode.shutdown();
            app.stop();
            AppHibernateSessionFactory.setSessionFactory(null);
        }, "shutdown-hook"));

        if (accessControl.isDemoMode()) {
            log.info("Recipe notebook DEMO running on http://localhost:{} (open editing, resets every {} min)",
                    app.port(), DemoMode.resetIntervalMinutes());
        } else if (accessControl.isSplitPortMode()) {
            log.info("Recipe notebook running in split-port mode (public read-only: http://localhost:{}, editor: http://localhost:{})",
                    app.port(), JavalinApp.getEditorLocalPort(app));
        } else {
            log.info("Recipe notebook running on http://localhost:{} (hidden passkey login: {})",
                    app.port(), accessControl.loginPath());
        }
    }
}
