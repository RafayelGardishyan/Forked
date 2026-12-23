/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import forked.models.AuthSession;
import forked.models.IngredientItem;
import forked.models.OwnerAccount;
import forked.models.Recipe;
import forked.models.Unit;
import forked.security.AccessControl;
import forked.security.PasskeyService;
import io.javalin.Javalin;
import jakarta.persistence.PersistenceException;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.Configuration;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.JDBCConnectionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreAndInfraTest {

    private SessionFactory sessionFactory;

    @BeforeEach
    void setUp() {
        Properties props = new Properties();
        props.put(AvailableSettings.JAKARTA_JDBC_DRIVER, "org.h2.Driver");
        props.put(AvailableSettings.JAKARTA_JDBC_URL,
                "jdbc:h2:mem:core_infra_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        props.put(AvailableSettings.JAKARTA_JDBC_USER, "sa");
        props.put(AvailableSettings.JAKARTA_JDBC_PASSWORD, "");
        props.put(AvailableSettings.HBM2DDL_AUTO, "create-drop");
        sessionFactory = AppHibernateSessionFactory.buildSessionFactory(AppHibernateConfig.configuration(props));
        AppHibernateSessionFactory.setSessionFactory(sessionFactory);
    }

    @AfterEach
    void tearDown() {
        DemoMode.shutdown();
        AppHibernateSessionFactory.setSessionFactory(null);
    }

    @Test
    void appHibernateConfigCoversDemoAndPostgresSettings() {
        Configuration defaultCfg = AppHibernateConfig.configuration();
        assertEquals("org.postgresql.Driver", defaultCfg.getProperty(AvailableSettings.JAKARTA_JDBC_DRIVER));

        Configuration demoH2 = AppHibernateConfig.configuration(new Properties(), true, k -> null);
        assertEquals("org.h2.Driver", demoH2.getProperty(AvailableSettings.JAKARTA_JDBC_DRIVER));
        assertEquals("create-drop", demoH2.getProperty(AvailableSettings.HBM2DDL_AUTO));

        Map<String, String> customEnv = Map.of(
                "DB_URL", "jdbc:postgresql://custom-host:5432/mydb",
                "DB_USER", "chef",
                "DB_PASSWORD", "secret",
                "DB_DDL_AUTO", "validate",
                "DB_HIGHLIGHT_SQL", "true"
        );
        Configuration demoWithExternalDb = AppHibernateConfig.configuration(new Properties(), true, customEnv::get);
        assertEquals("jdbc:postgresql://custom-host:5432/mydb",
                demoWithExternalDb.getProperty(AvailableSettings.JAKARTA_JDBC_URL));
        assertEquals("chef", demoWithExternalDb.getProperty(AvailableSettings.JAKARTA_JDBC_USER));
        assertEquals("validate", demoWithExternalDb.getProperty(AvailableSettings.HBM2DDL_AUTO));
        assertEquals("true", demoWithExternalDb.getProperty(AvailableSettings.HIGHLIGHT_SQL));
    }

    @Test
    void appHibernateSessionFactoryHandlesInvalidConfigGracefully() {
        Properties bad = new Properties();
        bad.put(AvailableSettings.JAKARTA_JDBC_DRIVER, "com.example.NonExistentDriver");
        bad.put(AvailableSettings.JAKARTA_JDBC_URL, "jdbc:invalid://nope");
        Configuration badCfg = AppHibernateConfig.configuration(bad);
        assertThrows(IllegalStateException.class, () -> AppHibernateSessionFactory.buildSessionFactory(badCfg));
    }

    @Test
    void demoModeSchedulerAndIntervalParsingWork() {
        assertEquals(5, DemoMode.parseResetIntervalMinutes(null));
        assertEquals(5, DemoMode.parseResetIntervalMinutes("  "));
        assertEquals(5, DemoMode.parseResetIntervalMinutes("not-a-number"));
        assertEquals(1, DemoMode.parseResetIntervalMinutes("0"));
        assertEquals(1, DemoMode.parseResetIntervalMinutes("-10"));
        assertEquals(12, DemoMode.parseResetIntervalMinutes(" 12 "));

        DemoMode.shutdown(); // safe when no scheduler active
        DemoMode.seedAndScheduleReset();
        assertFalse(RecipeRepository.findAll(null).isEmpty());
        // Calling a second time shuts down the prior scheduler cleanly
        DemoMode.seedAndScheduleReset();
        DemoMode.shutdown();
    }

    @Test
    void mainStartsAndStopsInPasskeyDemoAndSplitPortModes() {
        Javalin passkeyApp = Main.startServer(new AccessControl("/login", false, false), new PasskeyService(), 0, null);
        assertTrue(passkeyApp.port() > 0);
        assertEquals(-1, JavalinApp.getEditorLocalPort(passkeyApp));
        Main.shutdownServer(passkeyApp);

        Javalin demoApp = Main.startServer(new AccessControl("/login", true, false), new PasskeyService(), 0, null);
        assertTrue(demoApp.port() > 0);
        Main.shutdownServer(demoApp);

        Javalin splitApp = Main.startServer(new AccessControl("/login", false, true), new PasskeyService(), 0, 0);
        assertTrue(splitApp.port() > 0);
        assertTrue(JavalinApp.getEditorLocalPort(splitApp) > 0);
        Main.shutdownServer(splitApp);

        Main.shutdownServer(null);
    }

    @Test
    void javalinAppHelpersParsePortsAndTranslateErrors() {
        assertEquals(8080, JavalinApp.parseEnvPort("FORKED_NONEXISTENT_TEST_PORT_VAR", 8080));
        assertEquals(8080, JavalinApp.parsePort(null, 8080));
        assertEquals(8080, JavalinApp.parsePort("  ", 8080));
        assertEquals(8080, JavalinApp.parsePort("abc", 8080));
        assertEquals(9090, JavalinApp.parsePort(" 9090 ", 8080));

        assertTrue(JavalinApp.friendlyServerErrorMessage(
                new ConstraintViolationException("dup", new SQLException("violated"), "c_check")
        ).contains("Database constraint error"));
        assertTrue(JavalinApp.friendlyServerErrorMessage(
                new RuntimeException(new PersistenceException("tx failed"))
        ).contains("Database error"));
        assertTrue(JavalinApp.friendlyServerErrorMessage(
                new JDBCConnectionException("conn lost", new SQLException("refused"))
        ).contains("Database error"));
        assertTrue(JavalinApp.friendlyServerErrorMessage(
                new IllegalArgumentException("boom")
        ).contains("Unexpected server error"));
    }

    @Test
    void recipeRepositoryCoversBackfillSlugCollisionsAndMissingKeys() {
        assertTrue(RecipeRepository.findBySlugOrId(null).isEmpty());
        assertTrue(RecipeRepository.findBySlugOrId("   ").isEmpty());
        assertTrue(RecipeRepository.findBySlugOrId("999999999999999999999").isEmpty());
        assertTrue(RecipeRepository.findBySlugOrId("non-existent").isEmpty());
        assertTrue(RecipeRepository.updateByKey("", Recipe.newRecipe("X")).isEmpty());
        assertTrue(RecipeRepository.updateByKey("999999999999999999999", Recipe.newRecipe("X")).isEmpty());
        assertTrue(RecipeRepository.updateByKey("missing", Recipe.newRecipe("X")).isEmpty());
        assertFalse(RecipeRepository.deleteByKey(null));
        assertFalse(RecipeRepository.deleteByKey("missing"));

        // Persist raw recipes without slugs to exercise backfillSlugsAndIngredients + duplicate slug suffixes
        AppHibernate.inTransaction(session -> {
            Recipe a = Recipe.newRecipe("Pancakes");
            a.setSlug("pancakes");
            a.getIngredientItems().add(IngredientItem.section("Dry"));
            a.getIngredientItems().add(IngredientItem.ingredient("Flour", new BigDecimal("200"), Unit.GRAMS));
            session.persist(a);

            Recipe b = Recipe.newRecipe("Pancakes");
            b.setSlug(null);
            b.getIngredientItems().add(IngredientItem.ingredient("Flour", new BigDecimal("2"), Unit.CUPS));
            session.persist(b);

            Recipe c = Recipe.newRecipe("Pancakes");
            c.setSlug("   ");
            session.persist(c);
        });

        RecipeRepository.backfillSlugsAndIngredients(sessionFactory);

        List<Recipe> all = RecipeRepository.findAll(null);
        List<String> slugs = all.stream().map(Recipe::getSlug).toList();
        assertTrue(slugs.contains("pancakes"));
        assertTrue(slugs.contains("pancakes-2"));
        assertTrue(slugs.contains("pancakes-3"));

        // Update by numeric ID and delete by slug
        Recipe second = RecipeRepository.findBySlugOrId("pancakes-2").orElseThrow();
        assertTrue(RecipeRepository.findBySlugOrId(String.valueOf(second.getId())).isPresent());
        Recipe updatedPayload = Recipe.newRecipe("Pancakes");
        updatedPayload.setVariant("Blueberry");
        Optional<Recipe> updated = RecipeRepository.updateByKey(String.valueOf(second.getId()), updatedPayload);
        assertTrue(updated.isPresent());
        assertEquals("pancakes-blueberry", updated.get().getSlug());

        assertTrue(RecipeRepository.deleteByKey("pancakes-blueberry"));
        assertFalse(RecipeRepository.deleteByKey("pancakes-blueberry"));

        // Creating a fourth identical "Pancakes" collides with pancakes and pancakes-3 -> gets pancakes-2
        Recipe created = RecipeRepository.create(Recipe.newRecipe("Pancakes"));
        assertEquals("pancakes-2", created.getSlug());
        Recipe createdFifth = RecipeRepository.create(Recipe.newRecipe("Pancakes"));
        assertEquals("pancakes-4", createdFifth.getSlug());
    }

    @Test
    void authRepositoryCoversEdgeCasesAndExpiredSessionPruning() {
        assertTrue(AuthRepository.findCredentialByCredentialId(null).isEmpty());
        assertTrue(AuthRepository.findCredentialByCredentialId("   ").isEmpty());
        assertTrue(AuthRepository.findAccountBySessionToken(null).isEmpty());
        assertTrue(AuthRepository.findAccountBySessionToken("   ").isEmpty());
        AuthRepository.deleteSession(null);
        AuthRepository.deleteSession("   ");
        AuthRepository.deleteSession("unknown-token");
        AuthRepository.updateSignCount(999999, 5L);

        assertThrows(IllegalStateException.class, () ->
                AuthRepository.addCredentialToAccount(99999, "Key", "cid", "acd", 0));
        assertThrows(IllegalStateException.class, () ->
                AuthRepository.createSession(99999));

        OwnerAccount owner = AuthRepository.createOwnerWithCredential(
                "chef", "Chef", "uh-1", "Primary", "cred-x", "acd-x", 0
        );

        // Insert an already-expired session and verify findAccountBySessionToken removes it
        String expiredRaw = "expired-session-token";
        String expiredHash = AuthRepository.sha256Hex(expiredRaw);
        AppHibernate.inTransaction(session -> {
            OwnerAccount attached = session.get(OwnerAccount.class, owner.getId());
            session.persist(new AuthSession(expiredHash, attached, Instant.now().minusSeconds(60)));
        });
        assertTrue(AuthRepository.findAccountBySessionToken(expiredRaw).isEmpty());
    }
}
