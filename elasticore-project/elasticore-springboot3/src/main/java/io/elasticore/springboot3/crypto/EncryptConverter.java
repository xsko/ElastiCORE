package io.elasticore.springboot3.crypto;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * A JPA column kept encrypted: the entity holds the value, the database {@code v1:...} ({@link FieldCrypto}) or what a
 * TextEncryptor bean of the application makes of it ({@link ColumnCipher}).
 *
 * <pre>
 * &#64;Convert(converter = EncryptConverter.class)
 * private String phone;
 * </pre>
 *
 * The 3.0 code writes it on an {@code @encrypt} field; without the generator name it in env.yml:
 * {@code encrypt: "@entity:jakarta.persistence.Convert(converter=io.elasticore.springboot3.crypto.EncryptConverter.class)"}.
 * The column must be long enough for the ciphertext - see the annotation guide's {@code @encrypt}.
 *
 * <p>A field with a policy ({@code @encrypt(policy=name)}) names a subclass the generator writes, which says it.
 */
@Converter
public class EncryptConverter implements AttributeConverter<String, String> {

    public EncryptConverter() {
        FieldCrypto.markUsed(policy());
    }

    /**
     * The name of the TextEncryptor bean that keeps the column - a constant, asked while the converter is made; "" for
     * the application's one, or the built-in cipher. A method and not a constructor's argument: Hibernate has Spring
     * make the converter, which would look for a bean for the argument.
     */
    protected String policy() {
        return "";
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        return ColumnCipher.encrypt(policy(), attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        return ColumnCipher.decrypt(policy(), dbData);
    }
}
