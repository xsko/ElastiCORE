package io.elasticore.springboot.autoconfigure;

import io.elasticore.springboot3.crypto.ColumnCipher;
import io.elasticore.springboot3.crypto.FieldCrypto;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

/**
 * The keys of the encrypted fields ({@code @encrypt}, or {@code EncryptConverter} named by hand), read from the
 * {@code elasticore.crypto.*} properties into {@link FieldCrypto} before any bean is made - Hibernate and MyBatis make
 * the converter and the type handler themselves, and they read the keys from there. So with the application's own
 * ciphers, its TextEncryptor beans: one a policy names, and without the key the only one ({@link ColumnCipher}).
 *
 * <p>A key that is set but malformed stops the start. A missing {@code elasticore.crypto.key} stops it once every
 * bean is made, where an encrypted field is mapped (the converter or the handler was made) and no bean keeps it - an
 * application without one starts as before. So does a policy ({@code @encrypt(policy=name)}) no TextEncryptor bean has
 * the name of. Where beans keep every column, the index key is needed only for a blind index.
 */
@AutoConfiguration
public class ElastiCoreCryptoAutoConfiguration {

    @Bean
    static Keys elastiCoreCryptoKeys() {
        return new Keys();
    }

    /** Installs the keys first, and checks them after every bean is made. */
    static class Keys implements BeanFactoryPostProcessor, EnvironmentAware, SmartInitializingSingleton {

        private Environment environment;
        private ConfigurableListableBeanFactory beans;

        @Override
        public void setEnvironment(Environment environment) {
            this.environment = environment;
        }

        @Override
        public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
            this.beans = beanFactory;
            FieldCrypto.install(FieldCrypto.of(environment::getProperty));
            ColumnCipher.install(beanFactory);
        }

        @Override
        public void afterSingletonsInstantiated() {
            if (FieldCrypto.used()) ColumnCipher.check(this::indexed);
        }

        private boolean indexed() {
            return FieldCrypto.indexed()
                    || (ClassUtils.isPresent("org.apache.ibatis.session.SqlSessionFactory", beans.getBeanClassLoader())
                            && MyBatisIndexes.any(beans));
        }
    }
}
