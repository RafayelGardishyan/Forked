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

package forked.security;

import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.converter.AttestedCredentialDataConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.credential.CredentialRecord;
import com.webauthn4j.credential.CredentialRecordImpl;
import com.webauthn4j.data.AuthenticationData;
import com.webauthn4j.data.AuthenticationParameters;
import com.webauthn4j.data.AuthenticationRequest;
import com.webauthn4j.data.RegistrationData;
import com.webauthn4j.data.RegistrationParameters;
import com.webauthn4j.data.RegistrationRequest;
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData;
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import forked.AuthRepository;
import forked.models.OwnerAccount;
import forked.models.PasskeyCredential;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles WebAuthn (Passkey) registration and authentication ceremonies using WebAuthn4J.
 * Challenges are single-use, stored in memory with a 5-minute TTL, and bounded in size.
 */
public final class PasskeyService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);
    private static final int MAX_PENDING_CHALLENGES = 1024;

    private final ObjectConverter objectConverter = new ObjectConverter();
    private final WebAuthnManager webAuthnManager = WebAuthnManager.createNonStrictWebAuthnManager(objectConverter);
    private final AttestedCredentialDataConverter attestedDataConverter =
            new AttestedCredentialDataConverter(objectConverter);

    private final Map<String, PendingRegistration> pendingRegistrations = new ConcurrentHashMap<>();
    private final Map<String, PendingLogin> pendingLogins = new ConcurrentHashMap<>();

    private record PendingRegistration(
            byte[] challenge,
            String rpId,
            String origin,
            Integer existingAccountId,
            String username,
            String displayName,
            String userHandle,
            String label,
            Instant expiresAt
    ) {}

    private record PendingLogin(
            byte[] challenge,
            String rpId,
            String origin,
            Instant expiresAt
    ) {}

    public record RegistrationVerifyPayload(
            String challengeId,
            String clientDataJSON,
            String attestationObject,
            String label
    ) {}

    public record LoginVerifyPayload(
            String challengeId,
            String credentialId,
            String clientDataJSON,
            String authenticatorData,
            String signature,
            String userHandle
    ) {}

    public Map<String, Object> beginRegistration(
            Context ctx,
            Optional<OwnerAccount> authenticatedOwner,
            String requestedUsername,
            String requestedDisplayName,
            String requestedLabel
    ) {
        purgeExpired();
        boolean accountExists = AuthRepository.hasAnyAccount();
        if (accountExists && authenticatedOwner.isEmpty()) {
            throw new ForbiddenResponse("An owner account is already configured. Sign in to add another passkey.");
        }

        String rpId = resolveRpId(ctx);
        String origin = resolveOrigin(ctx);
        String rpName = env("SITE_TITLE", "Recipes");

        Integer existingAccountId = null;
        String username;
        String displayName;
        String userHandle;
        List<Map<String, String>> excludeCredentials;

        if (authenticatedOwner.isPresent()) {
            OwnerAccount owner = authenticatedOwner.get();
            existingAccountId = owner.getId();
            username = owner.getUsername();
            displayName = owner.getDisplayName();
            userHandle = owner.getUserHandle();
            excludeCredentials = AuthRepository.findAllCredentials().stream()
                    .map(c -> Map.of("type", "public-key", "id", c.getCredentialId()))
                    .toList();
        } else {
            username = cleanOrDefault(requestedUsername, "owner");
            displayName = cleanOrDefault(requestedDisplayName, username);
            userHandle = randomBase64Url(32);
            excludeCredentials = List.of();
        }

        String label = cleanOrDefault(requestedLabel, existingAccountId == null ? "Primary Passkey" : "Additional Passkey");
        if (pendingRegistrations.size() >= MAX_PENDING_CHALLENGES) {
            throw new BadRequestResponse("Too many pending registration challenges. Try again shortly.");
        }
        byte[] challenge = randomBytes(32);
        String challengeId = randomBase64Url(24);
        pendingRegistrations.put(challengeId, new PendingRegistration(
                challenge,
                rpId,
                origin,
                existingAccountId,
                username,
                displayName,
                userHandle,
                label,
                Instant.now().plus(CHALLENGE_TTL)
        ));

        return Map.of(
                "challengeId", challengeId,
                "publicKey", Map.of(
                        "challenge", b64UrlEncode(challenge),
                        "rp", Map.of("id", rpId, "name", rpName),
                        "user", Map.of(
                                "id", userHandle,
                                "name", username,
                                "displayName", displayName
                        ),
                        "pubKeyCredParams", List.of(
                                Map.of("type", "public-key", "alg", -7),
                                Map.of("type", "public-key", "alg", -257)
                        ),
                        "timeout", 60000,
                        "attestation", "none",
                        "excludeCredentials", excludeCredentials,
                        "authenticatorSelection", Map.of(
                                "residentKey", "preferred",
                                "userVerification", "preferred"
                        )
                )
        );
    }

    public OwnerAccount finishRegistration(
            Optional<OwnerAccount> authenticatedOwner,
            RegistrationVerifyPayload payload
    ) {
        purgeExpired();
        if (payload == null || payload.challengeId() == null) {
            throw new BadRequestResponse("Missing registration challenge");
        }
        PendingRegistration pending = pendingRegistrations.remove(payload.challengeId());
        if (pending == null || pending.expiresAt().isBefore(Instant.now())) {
            throw new BadRequestResponse("Registration challenge expired or invalid");
        }

        boolean accountExists = AuthRepository.hasAnyAccount();
        if (pending.existingAccountId() == null && accountExists) {
            throw new ForbiddenResponse("An owner account already exists.");
        }
        if (pending.existingAccountId() != null && authenticatedOwner.isEmpty()) {
            throw new ForbiddenResponse("Sign in to register another passkey.");
        }

        try {
            byte[] clientDataJSON = b64UrlDecode(payload.clientDataJSON());
            byte[] attestationObject = b64UrlDecode(payload.attestationObject());

            RegistrationRequest request = new RegistrationRequest(attestationObject, clientDataJSON);
            ServerProperty serverProperty = new ServerProperty(
                    new Origin(pending.origin()),
                    pending.rpId(),
                    new DefaultChallenge(pending.challenge())
            );
            RegistrationParameters parameters = new RegistrationParameters(serverProperty, null, false, true);
            RegistrationData verified = webAuthnManager.verify(request, parameters);

            AttestedCredentialData acd = verified.getAttestationObject()
                    .getAuthenticatorData()
                    .getAttestedCredentialData();
            if (acd == null) {
                throw new BadRequestResponse("Authenticator did not return credential data");
            }

            String credentialId = b64UrlEncode(acd.getCredentialId());
            String serializedAcd = b64UrlEncode(attestedDataConverter.convert(acd));
            long signCount = verified.getAttestationObject().getAuthenticatorData().getSignCount();
            String finalLabel = cleanOrDefault(payload.label(), pending.label());

            if (pending.existingAccountId() != null) {
                AuthRepository.addCredentialToAccount(
                        pending.existingAccountId(),
                        finalLabel,
                        credentialId,
                        serializedAcd,
                        signCount
                );
                return authenticatedOwner.orElseThrow();
            }

            return AuthRepository.createOwnerWithCredential(
                    pending.username(),
                    pending.displayName(),
                    pending.userHandle(),
                    finalLabel,
                    credentialId,
                    serializedAcd,
                    signCount
            );
        } catch (BadRequestResponse | ForbiddenResponse e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestResponse("Passkey registration verification failed: " + e.getMessage());
        }
    }

    public Map<String, Object> beginLogin(Context ctx) {
        purgeExpired();
        List<PasskeyCredential> credentials = AuthRepository.findAllCredentials();
        if (credentials.isEmpty()) {
            throw new BadRequestResponse("No passkey account has been created yet.");
        }

        String rpId = resolveRpId(ctx);
        String origin = resolveOrigin(ctx);
        if (pendingLogins.size() >= MAX_PENDING_CHALLENGES) {
            throw new BadRequestResponse("Too many pending login challenges. Try again shortly.");
        }
        byte[] challenge = randomBytes(32);
        String challengeId = randomBase64Url(24);
        pendingLogins.put(challengeId, new PendingLogin(
                challenge,
                rpId,
                origin,
                Instant.now().plus(CHALLENGE_TTL)
        ));

        List<Map<String, String>> allowCredentials = credentials.stream()
                .map(c -> Map.of("type", "public-key", "id", c.getCredentialId()))
                .toList();

        return Map.of(
                "challengeId", challengeId,
                "publicKey", Map.of(
                        "challenge", b64UrlEncode(challenge),
                        "rpId", rpId,
                        "timeout", 60000,
                        "userVerification", "preferred",
                        "allowCredentials", allowCredentials
                )
        );
    }

    public OwnerAccount finishLogin(LoginVerifyPayload payload) {
        purgeExpired();
        if (payload == null || payload.challengeId() == null || payload.credentialId() == null) {
            throw new BadRequestResponse("Missing login verification payload");
        }
        PendingLogin pending = pendingLogins.remove(payload.challengeId());
        if (pending == null || pending.expiresAt().isBefore(Instant.now())) {
            throw new BadRequestResponse("Login challenge expired or invalid");
        }

        PasskeyCredential stored = AuthRepository.findCredentialByCredentialId(payload.credentialId())
                .orElseThrow(() -> new BadRequestResponse("Unknown passkey credential"));

        try {
            byte[] credentialIdBytes = b64UrlDecode(payload.credentialId());
            byte[] userHandleBytes = (payload.userHandle() == null || payload.userHandle().isBlank())
                    ? null
                    : b64UrlDecode(payload.userHandle());
            byte[] authenticatorDataBytes = b64UrlDecode(payload.authenticatorData());
            byte[] clientDataJsonBytes = b64UrlDecode(payload.clientDataJSON());
            byte[] signatureBytes = b64UrlDecode(payload.signature());

            AttestedCredentialData acd = attestedDataConverter.convert(
                    b64UrlDecode(stored.getAttestedCredentialData())
            );
            CredentialRecord credentialRecord = new CredentialRecordImpl(
                    new NoneAttestationStatement(),
                    null,
                    null,
                    null,
                    stored.getSignCount(),
                    acd,
                    null,
                    null,
                    null,
                    Set.of()
            );

            ServerProperty serverProperty = new ServerProperty(
                    new Origin(pending.origin()),
                    pending.rpId(),
                    new DefaultChallenge(pending.challenge())
            );
            AuthenticationRequest request = new AuthenticationRequest(
                    credentialIdBytes,
                    userHandleBytes,
                    authenticatorDataBytes,
                    clientDataJsonBytes,
                    signatureBytes
            );
            AuthenticationParameters parameters = new AuthenticationParameters(
                    serverProperty,
                    credentialRecord,
                    List.of(credentialIdBytes),
                    false,
                    true
            );
            AuthenticationData verified = webAuthnManager.verify(request, parameters);
            AuthRepository.updateSignCount(stored.getId(), verified.getAuthenticatorData().getSignCount());
            return stored.getAccount();
        } catch (BadRequestResponse e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestResponse("Passkey sign-in verification failed: " + e.getMessage());
        }
    }

    public static String resolveRpId(Context ctx) {
        String envRpId = System.getenv("WEBAUTHN_RP_ID");
        if (envRpId != null && !envRpId.isBlank()) {
            return envRpId.trim();
        }
        String host = resolveHost(ctx);
        if (host.startsWith("[")) {
            int close = host.indexOf(']');
            return close > 0 ? host.substring(1, close) : host;
        }
        int colon = host.indexOf(':');
        return colon > 0 ? host.substring(0, colon) : host;
    }

    public static String resolveOrigin(Context ctx) {
        String envOrigin = System.getenv("WEBAUTHN_ORIGIN");
        if (envOrigin != null && !envOrigin.isBlank()) {
            String trimmed = envOrigin.trim();
            while (trimmed.endsWith("/")) {
                trimmed = trimmed.substring(0, trimmed.length() - 1);
            }
            return trimmed;
        }
        String scheme = AccessControl.isHttpsRequest(ctx) ? "https" : "http";
        String host = resolveHost(ctx);
        return scheme + "://" + host;
    }

    private static String resolveHost(Context ctx) {
        String forwardedHost = ctx.header("X-Forwarded-Host");
        if (forwardedHost != null && !forwardedHost.isBlank()) {
            return forwardedHost.split(",")[0].trim();
        }
        String host = ctx.host();
        return (host == null || host.isBlank()) ? "localhost" : host.trim();
    }

    private void purgeExpired() {
        Instant now = Instant.now();
        pendingRegistrations.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));
        pendingLogins.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));
    }

    private static byte[] randomBytes(int len) {
        byte[] buf = new byte[len];
        RANDOM.nextBytes(buf);
        return buf;
    }

    private static String randomBase64Url(int len) {
        return b64UrlEncode(randomBytes(len));
    }

    public static String b64UrlEncode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static byte[] b64UrlDecode(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            throw new BadRequestResponse("Missing Base64URL field");
        }
        return Base64.getUrlDecoder().decode(encoded);
    }

    private static String cleanOrDefault(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return raw.trim();
    }

    private static String env(String key, String fallback) {
        String v = System.getenv(key);
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }
}
