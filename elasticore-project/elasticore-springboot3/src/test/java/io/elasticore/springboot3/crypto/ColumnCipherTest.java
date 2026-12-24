package io.elasticore.springboot3.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.springboot.autoconfigure.ElastiCoreCryptoAutoConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.ibatis.mapping.ResultMap;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.defaults.DefaultSqlSessionFactory;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedTypes;
import org.apache.ibatis.type.StringTypeHandler;
import org.apache.ibatis.type.TypeHandlerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.scope.ScopedProxyUtils;
import org.springframework.beans.factory.config.BeanDefinitionHolder;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.encrypt.TextEncryptor;

/**
 * An application's own cipher (issue 378): a TextEncryptor bean writes and reads the columns whose policy names it,
 * and without elasticore.crypto.key the only or the {@code @Primary} one those without a policy. With the key they are
 * the built-in AES-256-GCM's as before, and an application without the class starts as before.
 */
@ExtendWith(OutputCaptureExtension.class)
public class ColumnCipherTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ElastiCoreCryptoAutoConfiguration.class));

    /** A cipher one can see through: its name around the text. */
    static TextEncryptor cipher(String name) {
        return new TextEncryptor() {
            @Override
            public String encrypt(String text) {
                return name + "<" + text + ">";
            }

            @Override
            public String decrypt(String encryptedText) {
                assertTrue(encryptedText.startsWith(name + "<"), encryptedText);
                return encryptedText.substring(name.length() + 1, encryptedText.length() - 1);
            }
        };
    }

    /** What the generator writes for {@code @encrypt(policy=name)}. */
    public static class NamePolicyConverter extends EncryptConverter {
        @Override
        protected String policy() {
            return "name";
        }
    }

    @MappedTypes(NamePolicyHandler.class)
    public static class NamePolicyHandler extends EncryptTypeHandler {
        @Override
        protected String policy() {
            return "name";
        }
    }

    /** A scan for type handlers (mybatis.type-handlers-package) finds the generated class: it takes over no String. */
    @Test
    public void aScannedHandlerOfAPolicyBindsNoOtherText() {
        TypeHandlerRegistry registry = new TypeHandlerRegistry();
        registry.register(NamePolicyHandler.class);
        assertEquals(
                StringTypeHandler.class, registry.getTypeHandler(String.class).getClass());
        // Without the type said it would: MyBatis reads it from the class.
        registry.register(EncryptTypeHandler.class);
        assertEquals(
                EncryptTypeHandler.class, registry.getTypeHandler(String.class).getClass());
    }

    @Configuration
    static class One {
        @Bean
        TextEncryptor company() {
            return cipher("company");
        }
    }

    @Configuration
    static class Two {
        @Bean
        TextEncryptor name() {
            return cipher("name");
        }

        @Bean
        TextEncryptor phone() {
            return cipher("phone");
        }
    }

    @Configuration
    static class TwoAndAPrimary extends Two {
        @Bean
        @Primary
        TextEncryptor company() {
            return cipher("company");
        }
    }

    @AfterEach
    void forget() {
        FieldCrypto.reset();
    }

    @Test
    public void theOnlyBeanKeepsTheColumnsAndNoKeyIsAsked() {
        EncryptConverter converter = new EncryptConverter();
        runner.withUserConfiguration(One.class).run(context -> {
            assertNull(context.getStartupFailure());
            assertEquals("company<010-1234-5678>", converter.convertToDatabaseColumn("010-1234-5678"));
            assertEquals("010-1234-5678", converter.convertToEntityAttribute("company<010-1234-5678>"));
            assertNull(converter.convertToDatabaseColumn(null));
            assertNull(converter.convertToEntityAttribute(null));
        });
    }

    @Test
    public void theBeanIsUsedOverJdbcToo() throws Exception {
        EncryptTypeHandler plain = new EncryptTypeHandler();
        EncryptTypeHandler named = new NamePolicyHandler();
        runner.withUserConfiguration(TwoAndAPrimary.class).run(context -> {
            assertNull(context.getStartupFailure());
            try (Connection db = DriverManager.getConnection("jdbc:h2:mem:cipher" + System.nanoTime());
                    Statement s = db.createStatement()) {
                s.execute("create table person (phone varchar(50), name varchar(50))");
                try (PreparedStatement ps = db.prepareStatement("insert into person values (?, ?)")) {
                    plain.setParameter(ps, 1, "010", JdbcType.VARCHAR);
                    named.setParameter(ps, 2, "Kim", JdbcType.VARCHAR);
                    ps.executeUpdate();
                }
                try (ResultSet rs = s.executeQuery("select phone, name from person")) {
                    rs.next();
                    assertEquals("company<010>", rs.getString(1));
                    assertEquals("name<Kim>", rs.getString(2));
                    assertEquals("010", plain.getResult(rs, "phone"));
                    assertEquals("Kim", named.getResult(rs, "name"));
                    assertEquals("Kim", named.getResult(rs, 2));
                }
            }
        });
    }

    @Test
    public void aPolicyIsTheBeanOfThatName() {
        EncryptConverter named = new NamePolicyConverter();
        runner.withUserConfiguration(Two.class).run(context -> {
            assertNull(
                    context.getStartupFailure(),
                    "the other bean makes no doubt: no field asks for a bean without a name");
            assertEquals("name<Kim>", named.convertToDatabaseColumn("Kim"));
            assertEquals("Kim", named.convertToEntityAttribute("name<Kim>"));
        });
    }

    @Test
    public void aPolicyWithoutItsBeanStopsTheStartAndIsNamed() {
        new NamePolicyConverter();
        runner.withUserConfiguration(One.class)
                .run(context -> assertStopped(
                        context.getStartupFailure(),
                        "@encrypt(policy=name): no TextEncryptor bean is named \"name\"",
                        "there are company"));
        // The built-in cipher does not step in, whatever keys there are.
        runner.withPropertyValues(keys())
                .run(context -> assertStopped(
                        context.getStartupFailure(), "@encrypt(policy=name): no TextEncryptor bean is named \"name\""));
        // A bean of that name that is something else is not one.
        runner.withBean("name", String.class, () -> "Kim")
                .run(context -> assertStopped(
                        context.getStartupFailure(), "@encrypt(policy=name): no TextEncryptor bean is named \"name\""));
    }

    @Test
    public void withoutTheClassAPolicyIsNamedAndTheBuiltInCipherWorks() {
        FilteredClassLoader without = new FilteredClassLoader(TextEncryptor.class);
        EncryptConverter converter = new EncryptConverter();
        runner.withClassLoader(without).withPropertyValues(keys()).run(context -> {
            assertNull(context.getStartupFailure());
            String stored = converter.convertToDatabaseColumn("010");
            assertTrue(stored.startsWith("v1:"), stored);
            assertEquals("010", converter.convertToEntityAttribute(stored));
        });
        new NamePolicyConverter();
        runner.withClassLoader(without)
                .withPropertyValues(keys())
                .run(context -> assertStopped(
                        context.getStartupFailure(),
                        "@encrypt(policy=name): no TextEncryptor bean is named \"name\"",
                        "org.springframework.security:spring-security-crypto"));
    }

    @Test
    public void severalBeansNeedAPrimaryOneOrAPolicy() {
        EncryptConverter converter = new EncryptConverter();
        runner.withUserConfiguration(Two.class)
                .run(context -> assertStopped(
                        context.getStartupFailure(),
                        "an @encrypt field names no policy, and there are 2 TextEncryptor beans (name, phone)",
                        "@Primary",
                        "@encrypt(policy=name)"));
        runner.withUserConfiguration(TwoAndAPrimary.class).run(context -> {
            assertNull(context.getStartupFailure());
            assertEquals("company<x>", converter.convertToDatabaseColumn("x"));
        });
    }

    /** Spring Cloud registers one as an object, without a declaration, whether or not it has a key. */
    @Test
    public void anEncryptorTheApplicationDidNotDeclareChangesNothing() {
        EncryptConverter converter = new EncryptConverter();
        ApplicationContextRunner cloud = runner.withInitializer(
                context -> context.getBeanFactory().registerSingleton("textEncryptor", cipher("cloud")));
        cloud.withPropertyValues(keys()).run(context -> {
            assertNull(context.getStartupFailure());
            assertTrue(converter.convertToDatabaseColumn("x").startsWith("v1:"));
        });
        cloud.run(context -> assertStopped(context.getStartupFailure(), "elasticore.crypto.key is not set"));
        cloud.withUserConfiguration(One.class).run(context -> {
            assertNull(context.getStartupFailure());
            assertEquals("company<x>", converter.convertToDatabaseColumn("x"));
        });
    }

    /** A scoped bean is a proxy and its target: one cipher, and the proxy is it. */
    @Test
    public void aScopedBeanIsOne() {
        EncryptConverter converter = new EncryptConverter();
        runner.withInitializer(context -> {
                    BeanDefinitionRegistry registry = (BeanDefinitionRegistry) context.getBeanFactory();
                    BeanDefinitionHolder target = new BeanDefinitionHolder(
                            BeanDefinitionBuilder.genericBeanDefinition(TextEncryptor.class, () -> cipher("scoped"))
                                    .getBeanDefinition(),
                            "scoped");
                    BeanDefinitionHolder proxy = ScopedProxyUtils.createScopedProxy(target, registry, false);
                    registry.registerBeanDefinition(proxy.getBeanName(), proxy.getBeanDefinition());
                })
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertEquals("scoped<x>", converter.convertToDatabaseColumn("x"));
                });
    }

    /**
     * An upgrade switches no cipher: an application with an encrypted field has the key, and a bean it declares for
     * something else - one, or several without a @Primary - takes over no column.
     */
    @Test
    public void withTheKeyTheBuiltInCipherKeepsTheColumnsWhateverBeansThereAre(CapturedOutput output) {
        Map<String, String> keys = FieldCryptoTest.keys();
        String before = FieldCrypto.of(keys::get).encrypt("010-1234-5678");
        EncryptConverter converter = new EncryptConverter();
        for (Class<?> beans : new Class<?>[] {One.class, Two.class, TwoAndAPrimary.class}) {
            runner.withUserConfiguration(beans).withPropertyValues(set(keys)).run(context -> {
                assertNull(context.getStartupFailure());
                assertEquals("010-1234-5678", converter.convertToEntityAttribute(before));
                String now = converter.convertToDatabaseColumn("x");
                assertTrue(now.startsWith("v1:"), now);
                assertEquals("x", ColumnCipher.decrypt("", now));
            });
        }
        // Said for the one bean there is and for the @Primary one; of two without it, none would have been asked.
        String said =
                "@encrypt columns without a policy: the built-in cipher keeps them, as elasticore.crypto.key is set;"
                        + " for the TextEncryptor bean company, move that key to elasticore.crypto.keys.v1 or say"
                        + " @encrypt(policy=company)";
        assertEquals(2, output.getOut().split(Pattern.quote(said), -1).length - 1, output.getOut());
        assertFalse(output.getOut().contains("the TextEncryptor bean name"), output.getOut());
    }

    /** Built-in columns and a product's side by side: a policy is its bean's whether or not the key is set. */
    @Test
    public void aPolicyIsItsBeansBesideColumnsOfTheKey(CapturedOutput output) {
        EncryptConverter plain = new EncryptConverter();
        EncryptConverter named = new NamePolicyConverter();
        runner.withUserConfiguration(Two.class).withPropertyValues(keys()).run(context -> {
            assertNull(context.getStartupFailure());
            assertEquals("name<Kim>", named.convertToDatabaseColumn("Kim"));
            assertEquals("Kim", named.convertToEntityAttribute("name<Kim>"));
            assertTrue(plain.convertToDatabaseColumn("Kim").startsWith("v1:"));
        });
        assertFalse(output.getOut().contains("@encrypt columns without a policy"), output.getOut());
    }

    /** An application's cipher that also reads what the built-in one wrote, while its rows are moved over. */
    static TextEncryptor movingTo(String name) {
        TextEncryptor own = cipher(name);
        return new TextEncryptor() {
            @Override
            public String encrypt(String text) {
                return own.encrypt(text);
            }

            @Override
            public String decrypt(String text) {
                return text.startsWith("v1:") ? FieldCrypto.current().decrypt(text) : own.decrypt(text);
            }
        };
    }

    @Configuration
    static class Moving {
        @Bean
        TextEncryptor name() {
            return movingTo("name");
        }
    }

    /** From the built-in cipher to the application's: the key becomes an earlier one, and the bean writes. */
    @Test
    public void withItsKeyMovedToAnEarlierOneTheBeanTakesOverAndReadsTheOldRows(CapturedOutput output) {
        Map<String, String> before = FieldCryptoTest.keys();
        String old = FieldCrypto.of(before::get).encrypt("Kim");
        Map<String, String> after = Map.of(
                FieldCrypto.KEYS + "v1",
                before.get(FieldCrypto.KEY),
                FieldCrypto.INDEX_KEY,
                before.get(FieldCrypto.INDEX_KEY));
        EncryptConverter converter = new EncryptConverter();
        runner.withUserConfiguration(Moving.class)
                .withPropertyValues(set(after))
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertEquals("Kim", converter.convertToEntityAttribute(old));
                    assertEquals("name<Lee>", converter.convertToDatabaseColumn("Lee"));
                    assertEquals("Lee", converter.convertToEntityAttribute("name<Lee>"));
                });
        assertTrue(
                output.getOut()
                        .contains("@encrypt columns without a policy: the TextEncryptor bean name keeps them, as"
                                + " elasticore.crypto.key is not set; for the built-in cipher, set that key"),
                output.getOut());
    }

    /** The same by a policy on the fields, the key left where it is. */
    @Test
    public void aPolicyTakesOverWithTheKeyLeftAsItIs() {
        Map<String, String> keys = FieldCryptoTest.keys();
        String old = FieldCrypto.of(keys::get).encrypt("Kim");
        EncryptConverter converter = new NamePolicyConverter();
        runner.withUserConfiguration(Moving.class).withPropertyValues(set(keys)).run(context -> {
            assertNull(context.getStartupFailure());
            assertEquals("Kim", converter.convertToEntityAttribute(old));
            assertEquals("name<Lee>", converter.convertToDatabaseColumn("Lee"));
        });
    }

    @Test
    public void theIndexKeyIsAskedOnlyWhereABlindIndexIsKept() {
        new EncryptConverter();
        runner.withUserConfiguration(One.class).run(context -> assertNull(context.getStartupFailure()));

        // JPA: Hibernate makes the listener of an entity that has one.
        new BlindIndexListener();
        runner.withUserConfiguration(One.class)
                .run(context -> assertStopped(context.getStartupFailure(), "elasticore.crypto.index-key is not set"));
        runner.withUserConfiguration(One.class)
                .withPropertyValues(FieldCrypto.INDEX_KEY + "=" + FieldCryptoTest.newKey())
                .run(context -> assertNull(context.getStartupFailure()));
    }

    /** A MyBatis mapping of an entity that writes a blind index, and of one that does not. */
    @Test
    public void theIndexKeyIsAskedOfAMyBatisMappingWithABlindIndex() {
        new EncryptTypeHandler();
        runner.withUserConfiguration(One.class)
                .withBean(SqlSessionFactory.class, () -> mapping(Object.class))
                .run(context -> assertNull(context.getStartupFailure()));
        runner.withUserConfiguration(One.class)
                .withBean(SqlSessionFactory.class, () -> mapping(EncryptConverterHibernateTest.Person.class))
                .run(context -> assertStopped(context.getStartupFailure(), "elasticore.crypto.index-key is not set"));
    }

    private static SqlSessionFactory mapping(Class<?> type) {
        org.apache.ibatis.session.Configuration configuration = new org.apache.ibatis.session.Configuration();
        // Two maps of one short name, as two mappers of a project have: the short one is neither.
        for (String mapper : new String[] {"a.A", "b.B"}) {
            configuration.addResultMap(
                    new ResultMap.Builder(configuration, mapper + ".row", type, Collections.emptyList()).build());
        }
        return new DefaultSqlSessionFactory(configuration);
    }

    @Test
    public void withoutABeanBothKeysAreAskedAsBefore() {
        new EncryptConverter();
        runner.run(context -> assertStopped(context.getStartupFailure(), "elasticore.crypto.key is not set"));
        runner.withPropertyValues(FieldCrypto.KEY + "=" + FieldCryptoTest.newKey())
                .run(context -> assertStopped(context.getStartupFailure(), "elasticore.crypto.index-key is not set"));
        // A policy's bean beside a field of the built-in cipher: that one has its keys.
        new NamePolicyConverter();
        runner.withInitializer(context -> context.getBeanFactory().registerSingleton("name", cipher("name")))
                .run(context -> assertStopped(context.getStartupFailure(), "elasticore.crypto.key is not set"));
    }

    @Test
    public void whatAnApplicationWithoutSpringBootIsTold() {
        assertThrows(IllegalStateException.class, () -> ColumnCipher.encrypt("name", "x"));
        FieldCrypto.install(FieldCrypto.of(FieldCryptoTest.keys()::get));
        String stored = ColumnCipher.encrypt("", "x");
        assertTrue(stored.startsWith("v1:"), stored);
        assertEquals("x", ColumnCipher.decrypt("", stored));
        assertNull(ColumnCipher.encrypt("name", null));
        assertNull(ColumnCipher.decrypt("name", null));
        assertFalse(FieldCrypto.used());
    }

    private static String[] keys() {
        return set(FieldCryptoTest.keys());
    }

    private static String[] set(Map<String, String> properties) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> key : properties.entrySet()) out.add(key.getKey() + "=" + key.getValue());
        return out.toArray(new String[0]);
    }

    private static void assertStopped(Throwable failure, String... said) {
        assertNotNull(failure, "started");
        StringBuilder messages = new StringBuilder();
        for (Throwable t = failure; t != null; t = t.getCause())
            messages.append(t.getMessage()).append('\n');
        for (String s : said) assertTrue(messages.toString().contains(s), s + "\n---\n" + messages);
    }
}
