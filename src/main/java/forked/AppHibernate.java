/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import org.hibernate.Session;

import java.util.function.Consumer;
import java.util.function.Function;

public final class AppHibernate {

    private AppHibernate() {}

    public static void inTransaction(Consumer<Session> consumer) {
        AppHibernateSessionFactory.getSessionFactory().inTransaction(consumer);
    }

    public static <R> R fromTransaction(Function<Session, R> function) {
        return AppHibernateSessionFactory.getSessionFactory().fromTransaction(function);
    }
}
