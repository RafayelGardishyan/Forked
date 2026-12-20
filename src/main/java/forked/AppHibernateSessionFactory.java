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
