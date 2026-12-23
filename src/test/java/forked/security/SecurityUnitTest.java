/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.security;

import forked.AppHibernateConfig;
import forked.AppHibernateSessionFactory;
import forked.AuthRepository;
import forked.models.OwnerAccount;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityUnitTest {

    private SessionFactory sessionFactory;

    @BeforeEach
    void setUp() {
        Properties props = new Properties();
        props.put(AvailableSettings.JAKARTA_JDBC_DRIVER, "org.h2.Driver");
        props.put(AvailableSettings.JAKARTA_JDBC_URL,
                "jdbc:h2:mem:sec_unit_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        props.put(AvailableSettings.JAKARTA_JDBC_USER, "sa");
        props.put(AvailableSettings.JAKARTA_JDBC_PASSWORD, "");
        props.put(AvailableSettings.HBM2DDL_AUTO, "create-drop");
        sessionFactory = AppHibernateSessionFactory.buildSessionFactory(AppHibernateConfig.configuration(props));
        AppHibernateSessionFactory.setSessionFactory(sessionFactory);
    }

    @AfterEach
    void tearDown() {
        AppHibernateSessionFactory.setSessionFactory(null);
    }

    private static Context stubContext(String host, String forwardedHost, String forwardedProto, String scheme) {
        return (Context) Proxy.newProxyInstance(
                Context.class.getClassLoader(),
                new Class<?>[]{Context.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "header" -> {
                        String name = (String) args[0];
                        if ("X-Forwarded-Host".equalsIgnoreCase(name)) {
                            yield forwardedHost;
                        }
                        if ("X-Forwarded-Proto".equalsIgnoreCase(name)) {
                            yield forwardedProto;
                        }
                        yield null;
                    }
                    case "host" -> host;
                    case "scheme" -> scheme;
                    default -> null;
                }
        );
    }

    @Test
    void accessControlNormalizationAndEditorPortParsing() {
        assertEquals("/login", new AccessControl(null).loginPath());
        assertEquals("/login", new AccessControl("   ").loginPath());
        assertEquals("/login", new AccessControl("/").loginPath());
        assertEquals("/login", new AccessControl("///").loginPath());
        assertEquals("/secret-admin", new AccessControl("secret-admin///").loginPath());

        assertNull(AccessControl.parseOptionalEditorPort(null));
        assertNull(AccessControl.parseOptionalEditorPort("  "));
        assertNull(AccessControl.parseOptionalEditorPort("0"));
        assertNull(AccessControl.parseOptionalEditorPort("-10"));
        assertNull(AccessControl.parseOptionalEditorPort("not-a-port"));
        assertEquals(8081, AccessControl.parseOptionalEditorPort(" 8081 "));

        AccessControl fromEnv = AccessControl.fromEnv();
        assertTrue(fromEnv.isPasskeyMode());
        assertFalse(fromEnv.isSplitPortMode());

        // Demo mode takes precedence over split-port mode
        AccessControl demoOverSplit = new AccessControl("/login", true, true);
        assertTrue(demoOverSplit.isDemoMode());
        assertFalse(demoOverSplit.isSplitPortMode());
        assertFalse(demoOverSplit.isPasskeyMode());
        assertTrue(demoOverSplit.authenticatedOwner(stubContext("localhost", null, null, "http")).isEmpty());

        assertTrue(AccessControl.isHttpsRequest(stubContext("localhost", null, "https, http", "http")));
        assertFalse(AccessControl.isHttpsRequest(stubContext("localhost", null, "http", "https")));
        assertTrue(AccessControl.isHttpsRequest(stubContext("localhost", null, null, "https")));
        assertFalse(AccessControl.isHttpsRequest(stubContext("localhost", null, null, "http")));
    }

    @Test
    void passkeyServiceHostOriginAndErrorPaths() {
        assertEquals("custom.example", PasskeyService.resolveRpId(" custom.example ", "localhost:8080"));
        assertEquals("localhost", PasskeyService.resolveRpId(null, "localhost:8080"));
        assertEquals("recipes.dev", PasskeyService.resolveRpId("", "recipes.dev"));
        assertEquals("::1", PasskeyService.resolveRpId(null, "[::1]:8080"));
        assertEquals("[::1", PasskeyService.resolveRpId(null, "[::1"));

        assertEquals("https://recipes.dev", PasskeyService.resolveOrigin("https://recipes.dev///", false, "localhost"));
        assertEquals("https://recipes.dev:8443", PasskeyService.resolveOrigin(null, true, "recipes.dev:8443"));
        assertEquals("http://localhost:8080", PasskeyService.resolveOrigin("", false, "localhost:8080"));

        Context fwdCtx = stubContext("internal:8080", "recipes.rafayel.dev:443, proxy.local", "https", "http");
        assertEquals("recipes.rafayel.dev", PasskeyService.resolveRpId(fwdCtx));
        assertEquals("https://recipes.rafayel.dev:443", PasskeyService.resolveOrigin(fwdCtx));

        Context nullHostCtx = stubContext(null, null, null, "http");
        assertEquals("localhost", PasskeyService.resolveRpId(nullHostCtx));
        assertEquals("http://localhost", PasskeyService.resolveOrigin(nullHostCtx));

        assertThrows(BadRequestResponse.class, () -> PasskeyService.b64UrlDecode(null));
        assertThrows(BadRequestResponse.class, () -> PasskeyService.b64UrlDecode("   "));

        PasskeyService svc = new PasskeyService();
        assertThrows(BadRequestResponse.class, () -> svc.beginLogin(nullHostCtx));
        assertThrows(BadRequestResponse.class, () -> svc.finishRegistration(Optional.empty(), null));
        assertThrows(BadRequestResponse.class, () -> svc.finishRegistration(
                Optional.empty(),
                new PasskeyService.RegistrationVerifyPayload(null, "a", "b", "c")
        ));
        assertThrows(BadRequestResponse.class, () -> svc.finishRegistration(
                Optional.empty(),
                new PasskeyService.RegistrationVerifyPayload("unknown-id", "a", "b", "c")
        ));

        // Begin registration, then submit invalid attestation payload -> BadRequestResponse
        Map<String, Object> regOpts = svc.beginRegistration(nullHostCtx, Optional.empty(), null, null, null);
        String regChallengeId = (String) regOpts.get("challengeId");
        assertThrows(BadRequestResponse.class, () -> svc.finishRegistration(
                Optional.empty(),
                new PasskeyService.RegistrationVerifyPayload(regChallengeId, "e30", "e30", null)
        ));

        // Begin registration before owner exists, then create owner in DB, then finish -> ForbiddenResponse
        Map<String, Object> raceOpts = svc.beginRegistration(nullHostCtx, Optional.empty(), "owner", null, null);
        String raceChallengeId = (String) raceOpts.get("challengeId");
        OwnerAccount owner = AuthRepository.createOwnerWithCredential(
                "owner", "Owner", "uh", "Primary", "cred-1", "acd-invalid", 0
        );
        assertThrows(ForbiddenResponse.class, () -> svc.finishRegistration(
                Optional.empty(),
                new PasskeyService.RegistrationVerifyPayload(raceChallengeId, "e30", "e30", null)
        ));

        // Authenticated registration started, then finished without authentication -> ForbiddenResponse
        Map<String, Object> addOpts = svc.beginRegistration(nullHostCtx, Optional.of(owner), null, null, "Second");
        String addChallengeId = (String) addOpts.get("challengeId");
        assertThrows(ForbiddenResponse.class, () -> svc.finishRegistration(
                Optional.empty(),
                new PasskeyService.RegistrationVerifyPayload(addChallengeId, "e30", "e30", null)
        ));

        // Login error paths
        assertThrows(BadRequestResponse.class, () -> svc.finishLogin(null));
        assertThrows(BadRequestResponse.class, () -> svc.finishLogin(
                new PasskeyService.LoginVerifyPayload(null, "cred-1", "a", "b", "c", null)
        ));
        assertThrows(BadRequestResponse.class, () -> svc.finishLogin(
                new PasskeyService.LoginVerifyPayload("bad-challenge", "cred-1", "a", "b", "c", null)
        ));

        Map<String, Object> loginOpts1 = svc.beginLogin(nullHostCtx);
        String loginCid1 = (String) loginOpts1.get("challengeId");
        assertThrows(BadRequestResponse.class, () -> svc.finishLogin(
                new PasskeyService.LoginVerifyPayload(loginCid1, "unknown-cred", "e30", "e30", "e30", null)
        ));

        Map<String, Object> loginOpts2 = svc.beginLogin(nullHostCtx);
        String loginCid2 = (String) loginOpts2.get("challengeId");
        assertThrows(BadRequestResponse.class, () -> svc.finishLogin(
                new PasskeyService.LoginVerifyPayload(loginCid2, "cred-1", "e30", "e30", "e30", "e30")
        ));

        // Challenge limit guard (1024 pending logins)
        PasskeyService bounded = new PasskeyService();
        for (int i = 0; i < 1024; i++) {
            bounded.beginLogin(nullHostCtx);
        }
        assertThrows(BadRequestResponse.class, () -> bounded.beginLogin(nullHostCtx));

        for (int i = 0; i < 1024; i++) {
            bounded.beginRegistration(nullHostCtx, Optional.of(owner), null, null, "Key");
        }
        assertThrows(BadRequestResponse.class, () -> bounded.beginRegistration(nullHostCtx, Optional.of(owner), null, null, "Key"));
    }
}
