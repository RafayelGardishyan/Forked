/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import forked.models.AuthSession;
import forked.models.Ingredient;
import forked.models.OwnerAccount;
import forked.models.PasskeyCredential;
import forked.models.Recipe;
import forked.models.UnitConverter;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.Configuration;

import java.util.Properties;

/**
 * Builds the Hibernate {@link Configuration} from environment variables,
 * with sensible defaults for local PostgreSQL development and Docker Compose.
 */
public class AppHibernateConfig {

    public static Configuration configuration() {
        return configuration(new Properties());
    }

    public static Configuration configuration(Properties overrides) {
        var configuration = new Configuration();
        var settings = new Properties();
        boolean demoInMemory = DemoMode.isEnabled() && (System.getenv("DB_URL") == null || System.getenv("DB_URL").isBlank());
        if (demoInMemory) {
            settings.put(AvailableSettings.JAKARTA_JDBC_DRIVER, "org.h2.Driver");
            settings.put(AvailableSettings.JAKARTA_JDBC_URL,
                    "jdbc:h2:mem:forked_demo;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
            settings.put(AvailableSettings.JAKARTA_JDBC_USER, "sa");
            settings.put(AvailableSettings.JAKARTA_JDBC_PASSWORD, "");
            settings.put(AvailableSettings.HBM2DDL_AUTO, "create-drop");
        } else {
            settings.put(AvailableSettings.JAKARTA_JDBC_DRIVER, env("DB_DRIVER", "org.postgresql.Driver"));
            settings.put(AvailableSettings.JAKARTA_JDBC_URL, env("DB_URL", "jdbc:postgresql://localhost:5432/recipes"));
            settings.put(AvailableSettings.JAKARTA_JDBC_USER, env("DB_USER", "recipes"));
            settings.put(AvailableSettings.JAKARTA_JDBC_PASSWORD, env("DB_PASSWORD", "recipes"));
            settings.put(AvailableSettings.HBM2DDL_AUTO, env("DB_DDL_AUTO", "update"));
        }
        settings.put(AvailableSettings.HIGHLIGHT_SQL, env("DB_HIGHLIGHT_SQL", "false"));
        settings.putAll(overrides);

        configuration.setProperties(settings);
        configuration.addAnnotatedClass(Recipe.class);
        configuration.addAnnotatedClass(Ingredient.class);
        configuration.addAnnotatedClass(OwnerAccount.class);
        configuration.addAnnotatedClass(PasskeyCredential.class);
        configuration.addAnnotatedClass(AuthSession.class);
        configuration.addAnnotatedClass(UnitConverter.class);
        return configuration;
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return (value == null || value.isBlank()) ? fallback : value;
    }
}
