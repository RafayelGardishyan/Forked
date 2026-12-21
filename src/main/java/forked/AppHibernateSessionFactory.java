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
public class AppHibernateSessionFactory {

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
     * Ensures any pre-existing recipes have unique URL slugs and are synced
     * into the global ingredient autocomplete dictionary on startup.
     */
    private static void backfillMetadata(SessionFactory factory) {
        try {
            RecipeRepository.backfillSlugsAndIngredients(factory);
        } catch (Exception ex) {
            log.debug("Skipped slugs and global ingredients backfill: {}", ex.getMessage());
        }
    }
}
