package silmu.portal.common;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class SecretCrypto {
    private final String encryption;
    private final String search;
    private final SecureRandom random = new SecureRandom();
    public SecretCrypto(@Value("${CARD_ENCRYPTION_KEY:}") String encryption,
                        @Value("${CARD_SEARCH_HASH_KEY:}") String search) {
        this.encryption = encryption; this.search = search;
    }
    private byte[] key(String value) {
        try {
            byte[] key = Base64.getDecoder().decode(value);
            if (key.length != 32) throw new IllegalArgumentException();
            return key;
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "cb.cryptoMissing");
        }
    }
    public void validateKeys(){key(encryption);key(search);}
    public byte[] encrypt(byte[] input) {
        try {
            byte[] nonce = new byte[12]; random.nextBytes(nonce);
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key(encryption), "AES"), new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(input), result = new byte[nonce.length + encrypted.length];
            System.arraycopy(nonce,0,result,0,12); System.arraycopy(encrypted,0,result,12,encrypted.length);
            return result;
        } catch (GeneralSecurityException ex) { throw new IllegalStateException("Encryption failed", ex); }
    }
    public byte[] decrypt(byte[] input) {
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key(encryption), "AES"),
                    new GCMParameterSpec(128, Arrays.copyOf(input,12)));
            return cipher.doFinal(input,12,input.length-12);
        } catch (GeneralSecurityException ex) { throw new IllegalStateException("Decryption failed", ex); }
    }
    public byte[] encryptText(String value) { return encrypt(value.getBytes(StandardCharsets.UTF_8)); }
    public String decryptText(byte[] value) { return new String(decrypt(value),StandardCharsets.UTF_8); }
    public String searchHash(String value) {
        try {
            var mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(key(search),"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) { throw new IllegalStateException(ex); }
    }
    public static String digest(String value) { return digest(value.getBytes(StandardCharsets.UTF_8)); }
    public static String digest(byte[] value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    public String token() { byte[] bytes = new byte[32]; random.nextBytes(bytes); return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
}
