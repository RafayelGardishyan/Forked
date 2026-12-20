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

import forked.models.AuthSession;
import forked.models.OwnerAccount;
import forked.models.PasskeyCredential;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Persistence operations for the owner account, WebAuthn passkeys, and hashed session cookies.
 * Raw session tokens are returned only once on creation and never stored in plaintext.
 */
public class AuthRepository {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration SESSION_TTL = Duration.ofDays(30);

    public static boolean hasAnyAccount() {
        return AppHibernate.fromTransaction(session -> {
            Long count = session.createQuery("select count(c) from PasskeyCredential c", Long.class)
                    .getSingleResult();
            return count != null && count > 0;
        });
    }

    public static List<PasskeyCredential> findAllCredentials() {
        return AppHibernate.fromTransaction(session ->
                session.createQuery("from PasskeyCredential order by id asc", PasskeyCredential.class)
                        .getResultList()
        );
    }

    public static Optional<PasskeyCredential> findCredentialByCredentialId(String credentialId) {
        if (credentialId == null || credentialId.isBlank()) {
            return Optional.empty();
        }
        return AppHibernate.fromTransaction(session ->
                session.createQuery("from PasskeyCredential where credentialId = :cid", PasskeyCredential.class)
                        .setParameter("cid", credentialId)
                        .uniqueResultOptional()
        );
    }

    public static OwnerAccount createOwnerWithCredential(
            String username,
            String displayName,
            String userHandle,
            String credentialLabel,
            String credentialId,
            String attestedCredentialData,
            long signCount
    ) {
        return AppHibernate.fromTransaction(session -> {
            OwnerAccount account = new OwnerAccount(username, displayName, userHandle);
            session.persist(account);
            PasskeyCredential cred = new PasskeyCredential(
                    account,
                    credentialLabel,
                    credentialId,
                    attestedCredentialData,
                    signCount
            );
            session.persist(cred);
            session.flush();
            return account;
        });
    }

    public static PasskeyCredential addCredentialToAccount(
            int accountId,
            String credentialLabel,
            String credentialId,
            String attestedCredentialData,
            long signCount
    ) {
        return AppHibernate.fromTransaction(session -> {
            OwnerAccount account = session.get(OwnerAccount.class, accountId);
            if (account == null) {
                throw new IllegalStateException("Owner account not found");
            }
            PasskeyCredential cred = new PasskeyCredential(
                    account,
                    credentialLabel,
                    credentialId,
                    attestedCredentialData,
                    signCount
            );
            session.persist(cred);
            session.flush();
            return cred;
        });
    }

    public static void updateSignCount(int credentialDbId, long newSignCount) {
        AppHibernate.inTransaction(session -> {
            PasskeyCredential cred = session.get(PasskeyCredential.class, credentialDbId);
            if (cred != null) {
                cred.setSignCount(newSignCount);
            }
        });
    }

    public static String createSession(int accountId) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        String tokenHash = sha256Hex(rawToken);

        AppHibernate.inTransaction(session -> {
            OwnerAccount account = session.get(OwnerAccount.class, accountId);
            if (account == null) {
                throw new IllegalStateException("Owner account not found");
            }
            Instant now = Instant.now();
            // Prune expired sessions opportunistically so the table stays bounded
            session.createMutationQuery("delete from AuthSession where expiresAt < :now")
                    .setParameter("now", now)
                    .executeUpdate();
            session.persist(new AuthSession(tokenHash, account, now.plus(SESSION_TTL)));
        });
        return rawToken;
    }

    public static Optional<OwnerAccount> findAccountBySessionToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String hash = sha256Hex(rawToken);
        return AppHibernate.fromTransaction(session -> {
            AuthSession authSession = session.get(AuthSession.class, hash);
            if (authSession == null) {
                return Optional.empty();
            }
            if (authSession.getExpiresAt().isBefore(Instant.now())) {
                session.remove(authSession);
                return Optional.empty();
            }
            return Optional.of(authSession.getAccount());
        });
    }

    public static void deleteSession(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        String hash = sha256Hex(rawToken);
        AppHibernate.inTransaction(session -> {
            AuthSession authSession = session.get(AuthSession.class, hash);
            if (authSession != null) {
                session.remove(authSession);
            }
        });
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
