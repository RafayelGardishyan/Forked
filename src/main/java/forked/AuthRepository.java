/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import forked.models.ApiToken;
import forked.models.AppSettings;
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
 * Persistence operations for the owner account, WebAuthn passkeys, hashed session cookies,
 * personal API tokens, and persisted application settings.
 * Raw session and API tokens are returned only once on creation and never stored in plaintext.
 */
public final class AuthRepository {

    public record CreatedApiToken(ApiToken token, String rawToken) {}

    public static final String API_TOKEN_PREFIX = "fk_";

    private AuthRepository() {}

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

    public static CreatedApiToken createApiToken(int accountId, String rawLabel) {
        String label = (rawLabel == null || rawLabel.isBlank()) ? "API Token" : rawLabel.trim();
        if (label.length() > 120) {
            label = label.substring(0, 120);
        }
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String rawToken = API_TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        String tokenPrefix = rawToken.substring(0, Math.min(rawToken.length(), 11));
        String tokenHash = sha256Hex(rawToken);

        String finalLabel = label;
        ApiToken persisted = AppHibernate.fromTransaction(session -> {
            OwnerAccount account = session.get(OwnerAccount.class, accountId);
            if (account == null) {
                throw new IllegalStateException("Owner account not found");
            }
            ApiToken token = new ApiToken(account, finalLabel, tokenPrefix, tokenHash, Instant.now());
            session.persist(token);
            session.flush();
            return token;
        });
        return new CreatedApiToken(persisted, rawToken);
    }

    public static List<ApiToken> findAllApiTokens() {
        return AppHibernate.fromTransaction(session ->
                session.createQuery("from ApiToken order by createdAt desc, id desc", ApiToken.class)
                        .getResultList()
        );
    }

    public static Optional<OwnerAccount> findAccountByApiToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String hash = sha256Hex(rawToken.trim());
        return AppHibernate.fromTransaction(session -> {
            Optional<ApiToken> found = session.createQuery("from ApiToken where tokenHash = :hash", ApiToken.class)
                    .setParameter("hash", hash)
                    .uniqueResultOptional();
            if (found.isEmpty()) {
                return Optional.empty();
            }
            ApiToken token = found.get();
            token.setLastUsedAt(Instant.now());
            return Optional.of(token.getAccount());
        });
    }

    public static boolean revokeApiToken(int tokenId) {
        return AppHibernate.fromTransaction(session -> {
            ApiToken token = session.get(ApiToken.class, tokenId);
            if (token == null) {
                return false;
            }
            session.remove(token);
            return true;
        });
    }

    public static boolean isApiPublicReadEnabled() {
        return AppHibernate.fromTransaction(session -> {
            AppSettings settings = session.get(AppSettings.class, AppSettings.SINGLETON_ID);
            return settings != null && settings.isApiPublicRead();
        });
    }

    public static boolean setApiPublicReadEnabled(boolean enabled) {
        return AppHibernate.fromTransaction(session -> {
            AppSettings settings = session.get(AppSettings.class, AppSettings.SINGLETON_ID);
            if (settings == null) {
                settings = new AppSettings(enabled);
                session.persist(settings);
            } else {
                settings.setApiPublicRead(enabled);
            }
            session.flush();
            return settings.isApiPublicRead();
        });
    }

    public static boolean isMcpEnabled() {
        return AppHibernate.fromTransaction(session -> {
            AppSettings settings = session.get(AppSettings.class, AppSettings.SINGLETON_ID);
            return settings != null && settings.isMcpEnabled();
        });
    }

    public static boolean setMcpEnabled(boolean enabled) {
        return AppHibernate.fromTransaction(session -> {
            AppSettings settings = session.get(AppSettings.class, AppSettings.SINGLETON_ID);
            if (settings == null) {
                settings = new AppSettings(false, enabled);
                session.persist(settings);
            } else {
                settings.setMcpEnabled(enabled);
            }
            session.flush();
            return settings.isMcpEnabled();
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
