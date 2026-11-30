package silmu.portal.common;

import jakarta.persistence.*;
import org.springframework.stereotype.Component;

@Component @Converter
public class EncryptedNumberConverter implements AttributeConverter<String,byte[]> {
    private final SecretCrypto crypto;
    public EncryptedNumberConverter(SecretCrypto crypto) { this.crypto = crypto; }
    public byte[] convertToDatabaseColumn(String value) { return value == null ? null : crypto.encryptText(value); }
    public String convertToEntityAttribute(byte[] value) { return value == null ? null : crypto.decryptText(value); }
}
