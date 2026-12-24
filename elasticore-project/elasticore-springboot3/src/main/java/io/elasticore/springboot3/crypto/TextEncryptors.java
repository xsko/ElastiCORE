package io.elasticore.springboot3.crypto;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.security.crypto.encrypt.TextEncryptor;

/**
 * The TextEncryptor beans of an application, by the policy that names them (ColumnCipher). The one class that names
 * TextEncryptor: made only where it is on the class path.
 *
 * <p>Without a policy only a bean the application declares counts (@Bean, @Component). Spring Cloud puts an encryptor
 * of its own beside them, for its {cipher} properties - an object without a declaration, which refuses every text
 * when it has no key - and is no cipher the application chose for its columns.
 */
final class TextEncryptors {

    private static final Log LOG = LogFactory.getLog(TextEncryptors.class);

    private final ConfigurableListableBeanFactory factory;
    private final Map<String, Optional<TextEncryptor>> found = new ConcurrentHashMap<>();

    TextEncryptors(ConfigurableListableBeanFactory factory) {
        this.factory = factory;
    }

    /** Whether a bean keeps the columns of this policy; "" the application's only bean, or its @Primary one. */
    boolean has(String policy) {
        return of(policy).isPresent();
    }

    String encrypt(String policy, String value) {
        return of(policy).orElseThrow().encrypt(value);
    }

    String decrypt(String policy, String stored) {
        return of(policy).orElseThrow().decrypt(stored);
    }

    /** The beans there are, for the message about one that is not. */
    String known() {
        String[] names = factory.getBeanNamesForType(TextEncryptor.class);
        return names.length == 0 ? "" : "; there are " + String.join(", ", names);
    }

    /** Which of the two keeps the columns without a policy, where the application has a bean for them, and what changes it. */
    void sayWhich(FieldCrypto builtIn) {
        List<String> declared = declared();
        if (declared.size() != 1) return;
        String bean = declared.get(0);
        LOG.info(
                builtIn.hasKey()
                        ? "@encrypt columns without a policy: the built-in cipher keeps them, as " + FieldCrypto.KEY
                                + " is set; for the TextEncryptor bean " + bean + ", move that key to "
                                + FieldCrypto.KEYS
                                + builtIn.version() + " or say @encrypt(policy=" + bean + ")"
                        : "@encrypt columns without a policy: the TextEncryptor bean " + bean + " keeps them, as "
                                + FieldCrypto.KEY + " is not set; for the built-in cipher, set that key");
    }

    private Optional<TextEncryptor> of(String policy) {
        Optional<TextEncryptor> known = found.get(policy);
        if (known == null) {
            String bean = policy.isEmpty() ? only() : named(policy);
            known = Optional.ofNullable(bean == null ? null : factory.getBean(bean, TextEncryptor.class));
            found.put(policy, known);
        }
        return known;
    }

    private String named(String policy) {
        return factory.containsBean(policy) && factory.isTypeMatch(policy, TextEncryptor.class) ? policy : null;
    }

    /** The application's only bean, or its @Primary one; null where it declares none. */
    private String only() {
        List<String> declared = declared();
        if (declared.size() < 2) return declared.isEmpty() ? null : declared.get(0);
        throw new IllegalStateException("an @encrypt field names no policy, and there are " + declared.size()
                + " TextEncryptor beans (" + String.join(", ", declared) + ") - make one @Primary, or name the bean:"
                + " @encrypt(policy=" + declared.get(0) + ")");
    }

    /** The beans the application declares, or the @Primary one of them alone. */
    private List<String> declared() {
        List<String> all = new ArrayList<>();
        List<String> primary = new ArrayList<>();
        for (String name : factory.getBeanNamesForType(TextEncryptor.class)) {
            if (!factory.containsBeanDefinition(name)) continue;
            BeanDefinition bean = factory.getMergedBeanDefinition(name);
            // The target behind a scoped proxy (@RefreshScope) is no candidate: the proxy is the bean.
            if (!bean.isAutowireCandidate()) continue;
            all.add(name);
            if (bean.isPrimary()) primary.add(name);
        }
        return primary.size() == 1 ? primary : all;
    }
}
