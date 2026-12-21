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
