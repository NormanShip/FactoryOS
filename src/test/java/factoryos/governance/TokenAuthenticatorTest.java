package factoryos.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 合成字符串仅供验证，无一是应用默认token或真实凭据。 */
final class TokenAuthenticatorTest {
    private static final String VIEWER = "V".repeat(32);
    private static final String OPERATOR = "O".repeat(64);
    private static final String MANAGER = "M".repeat(128);
    private final TokenAuthenticator authentication = new TokenAuthenticator(VIEWER, OPERATOR, MANAGER);

    @Test
    void exactTokensResolveOnlyTheThreeServerAssignedActors() {
        assertEquals(new Actor("viewer", Role.VIEWER), authenticate(VIEWER));
        assertEquals(new Actor("operator", Role.OPERATOR), authenticate(OPERATOR));
        assertEquals(new Actor("manager", Role.MANAGER), authenticate(MANAGER));
    }

    @Test
    void bearerSchemeIsCaseInsensitiveButTokenIsExact() {
        assertEquals(new Actor("viewer", Role.VIEWER),
                authentication.authenticate(List.of("bEaReR " + VIEWER)));
        refused(List.of("Bearer " + VIEWER.toLowerCase(java.util.Locale.ROOT)));
    }

    @Test
    void missingNullDuplicateAndCombinedAuthorizationAreRejected() {
        refused(null);
        refused(List.of());
        refused(Arrays.asList((String) null));
        refused(List.of("Bearer " + VIEWER, "Bearer " + VIEWER));
        refused(List.of("Bearer " + VIEWER, "Bearer " + MANAGER));
        refused(List.of("Bearer " + VIEWER + ", Bearer " + MANAGER));
    }

    @Test
    void malformedOrWrongCredentialsHaveOneNonSecretRefusal() {
        for (String header : List.of("", "Bearer", "Basic " + VIEWER, "Bearer\t" + VIEWER,
                " Bearer " + VIEWER, "Bearer  " + VIEWER, "Bearer " + VIEWER + " ",
                "Bearer " + "X".repeat(32), "Bearer " + "X".repeat(129),
                "Bearer " + "中".repeat(32))) {
            refused(List.of(header));
        }
    }

    @Test
    void allThreeConfiguredTokensMustBeValidAndDistinct() {
        for (String invalid : new String[] {null, "", "x".repeat(31), "x".repeat(129),
                "x".repeat(31) + ".", "x".repeat(31) + " ", "中".repeat(32)}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new TokenAuthenticator(invalid, OPERATOR, MANAGER));
            assertThrows(IllegalArgumentException.class,
                    () -> new TokenAuthenticator(VIEWER, invalid, MANAGER));
            assertThrows(IllegalArgumentException.class,
                    () -> new TokenAuthenticator(VIEWER, OPERATOR, invalid));
        }
        assertThrows(IllegalArgumentException.class,
                () -> new TokenAuthenticator(VIEWER, VIEWER, MANAGER));
        assertThrows(IllegalArgumentException.class,
                () -> new TokenAuthenticator(VIEWER, OPERATOR, VIEWER));
        assertThrows(IllegalArgumentException.class,
                () -> new TokenAuthenticator(VIEWER, OPERATOR, OPERATOR));
    }

    @Test
    void urlSafeUnderscoreAndHyphenAreAcceptedWithoutChangingIdentity() {
        String urlSafe = "aB0_-".repeat(7);
        TokenAuthenticator configured = new TokenAuthenticator(urlSafe, OPERATOR, MANAGER);
        assertEquals(new Actor("viewer", Role.VIEWER),
                configured.authenticate(List.of("Bearer " + urlSafe)));
    }

    private Actor authenticate(String token) {
        return authentication.authenticate(List.of("Bearer " + token));
    }

    private void refused(List<String> authorization) {
        AccessException failure = assertThrows(AccessException.class,
                () -> authentication.authenticate(authorization));
        assertEquals(401, failure.status());
        assertEquals("UNAUTHENTICATED", failure.code());
        assertFalse(failure.getMessage().contains(VIEWER));
        assertFalse(failure.getMessage().contains(OPERATOR));
        assertFalse(failure.getMessage().contains(MANAGER));
    }
}
