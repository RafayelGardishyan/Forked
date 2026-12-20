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

import org.hibernate.Session;

import java.util.function.Consumer;
import java.util.function.Function;

public class AppHibernate {

    public static void inTransaction(Consumer<Session> consumer) {
        AppHibernateSessionFactory.getSessionFactory().inTransaction(consumer);
    }

    public static <R> R fromTransaction(Function<Session, R> function) {
        return AppHibernateSessionFactory.getSessionFactory().fromTransaction(function);
    }
}
