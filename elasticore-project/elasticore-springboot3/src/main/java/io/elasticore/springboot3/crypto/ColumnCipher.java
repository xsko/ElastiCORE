package io.elasticore.springboot3.crypto;

import java.util.function.BooleanSupplier;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.util.ClassUtils;

/**
 * What an encrypted column holds, written and read: by the built-in AES-256-GCM of {@link FieldCrypto}, or by the
 * application's own cipher - a bean of Spring's {@code org.springframework.security.crypto.encrypt.TextEncryptor}. The
 * JPA converter and the MyBatis type handler ask here.
 *
 * <pre>
 * &#64;Bean
 * TextEncryptor companyCipher(CompanyCryptoClient client) { ... }     // phone: string(20) @encrypt
 *
 * &#64;Bean("name")
 * TextEncryptor nameCipher(CompanyCryptoClient client) { ... }        // name: string(100) @encrypt(policy=name)
 * </pre>
 *
 * A policy names a bean, and that bean keeps its columns. Columns without one ("") are the built-in cipher's where
 * {@code elasticore.crypto.key} is set, whatever beans there are: a bean an application has for something else, or adds,
 * never takes over values the key wrote. Without the key they are the application's only TextEncryptor's, or its
 * {@code @Primary} one's.
 *
 * <p>TextEncryptor is in the small spring-security-crypto jar, which an application without a cipher of its own need
 * not have: only {@link TextEncryptors} names it, made where the class is there.
 */
public final class ColumnCipher {

    private static final String TEXT_ENCRYPTOR = "org.springframework.security.crypto.encrypt.TextEncryptor";

    /** The application's beans; null where it does not have the class. */
    private static volatile TextEncryptors beans;

    private ColumnCipher() {}

    /** The text a column holds of a value; the policy its field names, "" for none. */
    public static String encrypt(String policy, String value) {
        if (value == null) return null;
        TextEncryptors own = own(policy);
        return own == null ? FieldCrypto.current().encrypt(value) : own.encrypt(policy, value);
    }

    /** The value a column's text holds; the policy as in {@link #encrypt}. */
    public static String decrypt(String policy, String stored) {
        if (stored == null) return null;
        TextEncryptors own = own(policy);
        return own == null ? FieldCrypto.current().decrypt(stored) : own.decrypt(policy, stored);
    }

    /** Asks this application's beans from now on: the auto-configuration, before any bean is made. */
    public static void install(ConfigurableListableBeanFactory factory) {
        beans = ClassUtils.isPresent(TEXT_ENCRYPTOR, factory.getBeanClassLoader()) ? new TextEncryptors(factory) : null;
    }

    /**
     * What the start of an application with an encrypted field asks: a bean for each policy one is mapped with. Where
     * the built-in cipher keeps a column, both of its keys, as ever; where beans keep them all, the index key alone,
     * and only with a blind index.
     *
     * @param indexed whether a mapped class keeps a blind index
     * @throws IllegalStateException a policy without its bean, a missing key: named in the message
     */
    public static void check(BooleanSupplier indexed) {
        boolean builtIn = false;
        for (String policy : FieldCrypto.policies()) builtIn |= own(policy) == null;
        if (builtIn) FieldCrypto.current().requireKeys();
        else if (indexed.getAsBoolean()) FieldCrypto.current().requireIndexKey();
        if (beans != null && FieldCrypto.policies().contains("")) beans.sayWhich(FieldCrypto.current());
    }

    /** The beans where one keeps the policy's columns; null where the built-in cipher does. */
    private static TextEncryptors own(String policy) {
        TextEncryptors b = beans;
        if (policy.isEmpty()) {
            return b == null || FieldCrypto.current().hasKey() || !b.has(policy) ? null : b;
        }
        if (b != null && b.has(policy)) return b;
        throw new IllegalStateException("@encrypt(policy=" + policy + "): no TextEncryptor bean is named \"" + policy
                + "\" - register one, @Bean(\"" + policy + "\") " + TEXT_ENCRYPTOR + ", from"
                + " org.springframework.security:spring-security-crypto" + (b == null ? "" : b.known()));
    }

    /** Forgets the beans - for a test. */
    static void reset() {
        beans = null;
    }
}
