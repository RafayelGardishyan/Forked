/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import forked.security.AccessControl;
import forked.security.PasskeyService;
import io.javalin.Javalin;
import lombok.extern.slf4j.Slf4j;

/**
 * Application entry point for the self-hosted recipe notebook.
 * Configures the HTTP server, hidden passkey login path, and graceful shutdown hooks.
 */
@Slf4j
public final class Main {

    private Main() {}

    public static void main(String[] args) {
        int port = JavalinApp.parseEnvPort("PORT", 8080);
        Integer editorPort = AccessControl.parseOptionalEditorPort();
        AccessControl accessControl = AccessControl.fromEnv();
        var app = startServer(accessControl, new PasskeyService(), port, editorPort);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> shutdownServer(app), "shutdown-hook"));
    }

    static Javalin startServer(
            AccessControl accessControl,
            PasskeyService passkeyService,
            int port,
            Integer editorPort
    ) {
        if (accessControl.isDemoMode()) {
            DemoMode.seedAndScheduleReset();
        }
        Javalin app = accessControl.isSplitPortMode()
                ? JavalinApp.create(accessControl, passkeyService, port, editorPort).start()
                : JavalinApp.create(accessControl, passkeyService).start(port);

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
        return app;
    }

    static void shutdownServer(Javalin app) {
        log.info("Shutting down recipe notebook...");
        DemoMode.shutdown();
        if (app != null) {
            app.stop();
        }
    }
}
