package io.elasticore.base.model.pub.rules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The persistence a domain's mode names, the third choice a bundle is made of.
 * JPA, MyBatis and MongoDB are generated; a new one takes its place on the
 * axis without changing what JPA gets.
 */
public class PersistenceAxisTest {

    @Test
    public void unsaidIsJpa() {
        assertEquals(RulesConfig.Persistence.JPA, RulesConfig.persistenceOfMode(null));
        assertEquals(RulesConfig.Persistence.JPA, RulesConfig.persistenceOfMode(" "));
    }

    @Test
    public void documentsBesideAPersistenceDoNotChangeIt() {
        assertEquals(RulesConfig.Persistence.JPA, RulesConfig.persistenceOfMode("jpa,uml"));
        assertEquals(RulesConfig.Persistence.MYBATIS, RulesConfig.persistenceOfMode("dsl, MyBatis"));
        assertNull(RulesConfig.persistenceOfMode("uml"));
    }

    @Test
    public void jpaIsWrittenWhenAModeNamesItWithAnother() {
        // 2.x writes both halves of "jpa,mongo"; the rule engine keeps writing the JPA one.
        assertEquals(RulesConfig.Persistence.JPA, RulesConfig.persistenceOfMode("mongo,jpa"));
        assertEquals(RulesConfig.Persistence.JPA, RulesConfig.persistenceOfMode("mybatis,jpa"));
        assertEquals(RulesConfig.Persistence.MONGO, RulesConfig.persistenceOfMode("mongodb"));
    }

    @Test
    public void everyPersistenceIsGenerated() {
        assertTrue(RulesConfig.Persistence.JPA.generated());
        assertTrue(RulesConfig.Persistence.MYBATIS.generated());
        assertTrue(RulesConfig.Persistence.MONGO.generated());
        assertTrue(RulesConfig.mongo("mongo"));
        assertTrue(RulesConfig.mongo("dsl,mongodb"));
        assertTrue(!RulesConfig.mongo("jpa,mongo"));
        assertTrue(!RulesConfig.mongo(null));
    }

    @Test
    public void mongoIsEveryArchitectureInJavaOrKotlin() {
        assertEquals(
                RulesConfig.MONGO_BUNDLE,
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.LAYERED, RulesConfig.Language.JAVA, RulesConfig.Persistence.MONGO));
        assertEquals(
                RulesConfig.MONGO_BUNDLE,
                RulesConfig.bundleFor(null, RulesConfig.Language.JAVA, RulesConfig.Persistence.MONGO));
        // The client is the same whatever the server stores it in.
        assertEquals(
                "ts-model",
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.HEXAGONAL,
                        RulesConfig.Language.TYPESCRIPT,
                        RulesConfig.Persistence.MONGO));
        // Kotlin layered since 3.1: refused before, so no existing output changes.
        assertEquals(
                RulesConfig.MONGO_BUNDLE_KT,
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.LAYERED, RulesConfig.Language.KOTLIN, RulesConfig.Persistence.MONGO));
        assertNull(RulesConfig.mongoRefusal(RulesConfig.Architecture.LAYERED, RulesConfig.Language.KOTLIN));
        // ddd and hexagonal since issue 412, in both languages.
        assertEquals(
                RulesConfig.MONGO_DDD_BUNDLE_KT,
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.DOMAIN_MODEL,
                        RulesConfig.Language.KOTLIN,
                        RulesConfig.Persistence.MONGO));
        assertEquals(
                RulesConfig.MONGO_HEXAGONAL_BUNDLE_KT,
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.HEXAGONAL,
                        RulesConfig.Language.KOTLIN,
                        RulesConfig.Persistence.MONGO));
        assertEquals(
                RulesConfig.MONGO_BUNDLE_KT,
                RulesConfig.mongoBundleOf("jpa-springboot-kt", RulesConfig.Language.KOTLIN));
        assertEquals(
                RulesConfig.MONGO_BUNDLE_KT,
                RulesConfig.mongoBundleOf(" mongo-springboot-kt ", RulesConfig.Language.KOTLIN));
        assertNull(RulesConfig.mongoBundleOf("mongo-springboot", RulesConfig.Language.KOTLIN));
        assertNull(RulesConfig.mongoBundleOf(null, RulesConfig.Language.KOTLIN));
        assertNull(RulesConfig.mongoBundleOf("mongo-springboot-kt", RulesConfig.Language.JAVA));
        assertEquals(
                RulesConfig.MONGO_BUNDLE, RulesConfig.mongoBundleOf("mongo-springboot", RulesConfig.Language.JAVA));
        assertEquals(
                RulesConfig.MONGO_DDD_BUNDLE,
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.DOMAIN_MODEL,
                        RulesConfig.Language.JAVA,
                        RulesConfig.Persistence.MONGO));
        assertEquals(
                RulesConfig.MONGO_HEXAGONAL_BUNDLE,
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.HEXAGONAL, RulesConfig.Language.JAVA, RulesConfig.Persistence.MONGO));
        for (RulesConfig.Architecture a : RulesConfig.Architecture.values()) {
            for (RulesConfig.Language l : RulesConfig.Language.values()) {
                assertNull(RulesConfig.mongoRefusal(a, l), a + " " + l);
            }
        }
        // A domain naming its architecture's bundle gets the MongoDB one of it; nothing else has one.
        assertEquals(RulesConfig.MONGO_BUNDLE, RulesConfig.mongoBundleOf("jpa-springboot-v3"));
        assertEquals(RulesConfig.MONGO_BUNDLE, RulesConfig.mongoBundleOf(" mongo-springboot "));
        assertEquals(RulesConfig.MONGO_DDD_BUNDLE, RulesConfig.mongoBundleOf("ddd-springboot"));
        assertEquals(RulesConfig.MONGO_DDD_BUNDLE, RulesConfig.mongoBundleOf("ddd-mongo-springboot"));
        assertEquals(RulesConfig.MONGO_HEXAGONAL_BUNDLE, RulesConfig.mongoBundleOf(" hexagonal-springboot "));
        assertEquals(RulesConfig.MONGO_HEXAGONAL_BUNDLE, RulesConfig.mongoBundleOf("hexagonal-mongo-springboot"));
        assertNull(RulesConfig.mongoBundleOf("ddd-springboot-kt"));
        assertNull(RulesConfig.mongoBundleOf("jpa-springboot"));
        assertNull(RulesConfig.mongoBundleOf(null));
        assertEquals(
                RulesConfig.MONGO_DDD_BUNDLE_KT,
                RulesConfig.mongoBundleOf("ddd-springboot-kt", RulesConfig.Language.KOTLIN));
        assertEquals(
                RulesConfig.MONGO_DDD_BUNDLE_KT,
                RulesConfig.mongoBundleOf("ddd-mongo-springboot-kt", RulesConfig.Language.KOTLIN));
        assertEquals(
                RulesConfig.MONGO_HEXAGONAL_BUNDLE_KT,
                RulesConfig.mongoBundleOf("hexagonal-springboot-kt", RulesConfig.Language.KOTLIN));
        assertEquals(
                RulesConfig.MONGO_HEXAGONAL_BUNDLE_KT,
                RulesConfig.mongoBundleOf("hexagonal-mongo-springboot-kt", RulesConfig.Language.KOTLIN));
        assertNull(RulesConfig.mongoBundleOf("ddd-springboot", RulesConfig.Language.KOTLIN));
        // The Kotlin name of each MongoDB bundle, for the refusal of a Java one in a Kotlin build.
        assertEquals(RulesConfig.MONGO_BUNDLE_KT, RulesConfig.kotlinCounterpartOf(RulesConfig.MONGO_BUNDLE));
        assertEquals(RulesConfig.MONGO_DDD_BUNDLE_KT, RulesConfig.kotlinCounterpartOf(RulesConfig.MONGO_DDD_BUNDLE));
        assertEquals(
                RulesConfig.MONGO_HEXAGONAL_BUNDLE_KT,
                RulesConfig.kotlinCounterpartOf(RulesConfig.MONGO_HEXAGONAL_BUNDLE));
    }

    @Test
    public void jpaNamesTheBundlesItAlwaysDid() {
        for (RulesConfig.Architecture a : RulesConfig.Architecture.values()) {
            for (RulesConfig.Language l : RulesConfig.Language.values()) {
                assertEquals(RulesConfig.bundleFor(a, l),
                        RulesConfig.bundleFor(a, l, RulesConfig.Persistence.JPA), a + "/" + l);
            }
        }
    }

    @Test
    public void myBatisIsJavaInEveryArchitecture() {
        assertEquals(RulesConfig.MYBATIS_BUNDLE, RulesConfig.bundleFor(
                RulesConfig.Architecture.LAYERED, RulesConfig.Language.JAVA, RulesConfig.Persistence.MYBATIS));
        assertEquals("ddd-mybatis-springboot", RulesConfig.bundleFor(
                RulesConfig.Architecture.DOMAIN_MODEL, RulesConfig.Language.JAVA, RulesConfig.Persistence.MYBATIS));
        assertEquals("hexagonal-mybatis-springboot", RulesConfig.bundleFor(
                RulesConfig.Architecture.HEXAGONAL, RulesConfig.Language.JAVA, RulesConfig.Persistence.MYBATIS));
        // A domain naming its architecture's bundle gets the MyBatis one of it.
        assertEquals("hexagonal-mybatis-springboot", RulesConfig.mybatisBundleOf("hexagonal-springboot"));
        assertEquals("ddd-mybatis-springboot", RulesConfig.mybatisBundleOf("ddd-springboot"));
        assertEquals(RulesConfig.MYBATIS_BUNDLE, RulesConfig.mybatisBundleOf("jpa-springboot-v3"));
        // And in Kotlin (issue 411).
        assertEquals(
                RulesConfig.MYBATIS_BUNDLE_KT,
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.LAYERED,
                        RulesConfig.Language.KOTLIN,
                        RulesConfig.Persistence.MYBATIS));
        assertEquals(
                "ddd-mybatis-springboot-kt",
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.DOMAIN_MODEL,
                        RulesConfig.Language.KOTLIN,
                        RulesConfig.Persistence.MYBATIS));
        assertEquals(
                "hexagonal-mybatis-springboot-kt",
                RulesConfig.bundleFor(
                        RulesConfig.Architecture.HEXAGONAL,
                        RulesConfig.Language.KOTLIN,
                        RulesConfig.Persistence.MYBATIS));
        assertNull(RulesConfig.mybatisRefusal(RulesConfig.Architecture.HEXAGONAL, RulesConfig.Language.KOTLIN));
        // A Kotlin run reads the Kotlin bundles as the Kotlin MyBatis ones, and the Java ones as before.
        for (String kt : new String[] {"jpa-springboot-kt", RulesConfig.MYBATIS_BUNDLE_KT}) {
            assertEquals(RulesConfig.MYBATIS_BUNDLE_KT, RulesConfig.mybatisBundleOf(kt, RulesConfig.Language.KOTLIN));
        }
        assertEquals(
                "ddd-mybatis-springboot-kt",
                RulesConfig.mybatisBundleOf("ddd-springboot-kt", RulesConfig.Language.KOTLIN));
        assertEquals(
                "hexagonal-mybatis-springboot-kt",
                RulesConfig.mybatisBundleOf("hexagonal-mybatis-springboot-kt", RulesConfig.Language.KOTLIN));
        assertNull(RulesConfig.mybatisBundleOf("hexagonal-springboot", RulesConfig.Language.KOTLIN));
        assertNull(RulesConfig.mybatisBundleOf(null, RulesConfig.Language.KOTLIN));
        assertEquals(
                "ddd-mybatis-springboot", RulesConfig.mybatisBundleOf("ddd-springboot", RulesConfig.Language.JAVA));
        assertEquals(RulesConfig.MYBATIS_BUNDLE_KT, RulesConfig.kotlinCounterpartOf(RulesConfig.MYBATIS_BUNDLE));
        assertEquals("ddd-mybatis-springboot-kt", RulesConfig.kotlinCounterpartOf("ddd-mybatis-springboot"));
        assertEquals(
                "hexagonal-mybatis-springboot-kt", RulesConfig.kotlinCounterpartOf("hexagonal-mybatis-springboot"));
        // The browser's model is the same whatever the server stores it in.
        assertEquals("ts-model", RulesConfig.bundleFor(
                RulesConfig.Architecture.LAYERED, RulesConfig.Language.TYPESCRIPT, RulesConfig.Persistence.MYBATIS));
    }
}
