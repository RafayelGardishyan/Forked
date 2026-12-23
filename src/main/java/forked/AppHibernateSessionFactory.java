/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import lombok.extern.slf4j.Slf4j;
import org.hibernate.SessionFactory;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.Configuration;

/**
 * Lazy singleton holder for the Hibernate {@link SessionFactory}.
 * Supports injecting an in-memory factory during automated tests.
 */
@Slf4j
public final class AppHibernateSessionFactory {

    private AppHibernateSessionFactory() {}

    private static volatile SessionFactory sessionFactory;

    public static synchronized SessionFactory getSessionFactory() {
        if (sessionFactory == null) {
            sessionFactory = buildSessionFactory(AppHibernateConfig.configuration());
        }
        return sessionFactory;
    }

    public static synchronized void setSessionFactory(SessionFactory customFactory) {
        if (sessionFactory != null && sessionFactory != customFactory && sessionFactory.isOpen()) {
            sessionFactory.close();
        }
        sessionFactory = customFactory;
    }

    public static SessionFactory buildSessionFactory(Configuration configuration) {
        try {
            var serviceRegistry = new StandardServiceRegistryBuilder()
                    .applySettings(configuration.getProperties())
                    .build();
            SessionFactory factory = configuration.buildSessionFactory(serviceRegistry);
            backfillMetadata(factory);
            return factory;
        } catch (Throwable ex) {
            log.error("Failed to create session factory", ex);
            throw new IllegalStateException("Failed to initialize database SessionFactory", ex);
        }
    }

    /**
     * Ensures any pre-existing databases drop stale enum CHECK constraints,
     * generate unique URL slugs, and sync global ingredient autocomplete entries.
     */
    private static void backfillMetadata(SessionFactory factory) {
        dropStaleEnumConstraints(factory);
        try {
            RecipeRepository.backfillSlugsAndIngredients(factory);
        } catch (Exception ex) {
            log.debug("Skipped slugs and global ingredients backfill: {}", ex.getMessage());
        }
    }

    /**
     * Hibernate {@code hbm2ddl.auto=update} creates CHECK constraints for enum
     * columns on initial table creation but never updates them when new enum
     * constants are added. Drop them on startup so upgrades stay seamless.
     */
    private static void dropStaleEnumConstraints(SessionFactory factory) {
        String[] statements = {
                "ALTER TABLE ingredients DROP CONSTRAINT IF EXISTS ingredients_default_unit_check",
                "ALTER TABLE recipe_ingredient_items DROP CONSTRAINT IF EXISTS recipe_ingredient_items_unit_check",
                "ALTER TABLE recipes DROP CONSTRAINT IF EXISTS recipes_portiontype_check"
        };
        for (String sql : statements) {
            try {
                factory.inTransaction(session -> session.createNativeMutationQuery(sql).executeUpdate());
            } catch (Exception ex) {
                log.debug("Skipped enum constraint cleanup ({}): {}", sql, ex.getMessage());
            }
        }
    }
}
