package devforge.crypto;

import devforge.config.AppConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Mesmo formato usado anteriormente pelo Node: base64(iv).base64(tag).base64(corpo)
 * com AES-256-GCM, então tokens já gravados no Supabase continuam legíveis.
 */
@Component
public class TokenCrypto {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int TAG_BYTES = TAG_BITS / 8;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public TokenCrypto(AppConfig config) {
        this(config.getTokenEncryptionKey());
    }

    public TokenCrypto(String hexKey) {
        this.key = new SecretKeySpec(HexFormat.of().parseHex(hexKey), "AES");
    }

    public String encrypt(String value) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] sealed = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] body = Arrays.copyOfRange(sealed, 0, sealed.length - TAG_BYTES);
            byte[] tag = Arrays.copyOfRange(sealed, sealed.length - TAG_BYTES, sealed.length);
            Base64.Encoder encoder = Base64.getEncoder();
            return encoder.encodeToString(iv) + "." + encoder.encodeToString(tag) + "." + encoder.encodeToString(body);
        } catch (Exception error) {
            throw new IllegalStateException("Falha ao cifrar o token.", error);
        }
    }

    public String decrypt(String value) {
        String[] parts = (value == null ? "" : value).split("\\.");
        if (parts.length != 3) {
            throw new IllegalStateException("Token GitHub armazenado em formato inválido. Utilize /login novamente.");
        }
        try {
            Base64.Decoder decoder = Base64.getDecoder();
            byte[] iv = decoder.decode(parts[0]);
            byte[] tag = decoder.decode(parts[1]);
            byte[] body = decoder.decode(parts[2]);
            byte[] sealed = new byte[body.length + tag.length];
            System.arraycopy(body, 0, sealed, 0, body.length);
            System.arraycopy(tag, 0, sealed, body.length, tag.length);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(sealed), StandardCharsets.UTF_8);
        } catch (Exception error) {
            throw new IllegalStateException("Token GitHub armazenado em formato inválido. Utilize /login novamente.", error);
        }
    }
}
