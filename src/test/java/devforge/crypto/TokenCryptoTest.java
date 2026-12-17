package devforge.crypto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TokenCryptoTest {

    private final TokenCrypto crypto = new TokenCrypto("00".repeat(32));

    @Test
    void encryptsAndDecrypts() {
        String token = "gho_example_token_123";
        String encrypted = crypto.encrypt(token);

        assertEquals(3, encrypted.split("\\.").length);
        assertEquals(token, crypto.decrypt(encrypted));
    }

    @Test
    void usesFreshIvForEachValue() {
        assertNotEquals(crypto.encrypt("same"), crypto.encrypt("same"));
    }

    @Test
    void rejectsMalformedValue() {
        assertThrows(IllegalStateException.class, () -> crypto.decrypt("abc"));
    }
}
