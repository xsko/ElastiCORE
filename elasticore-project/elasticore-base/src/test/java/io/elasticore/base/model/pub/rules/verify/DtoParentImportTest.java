package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A DTO extending a DTO of another domain names its parent by the simple
 * name, so the parent has to be imported. The clean output builds its import
 * list from what the class uses and counted the field types only; the
 * 2.x-compatible output gets there with a wildcard of the parent's package.
 * A parent of the same domain is in the same package and is not imported.
 * The fields an entity inherits through @extend are imported as the DTO and
 * the search DTO declare them (issue 483).
 */
public class DtoParentImportTest {

    private static final String AUTH = String.join("\n",
            "dto:",
            "  SignInRequest:",
            "    meta: dto",
            "    fields:",
            "      loginId:  string(50)",
            "      password: string(100)",
            "");

    private static final String APP = String.join("\n",
            "dto:",
            "  AppSignInRequest:",
            "    meta: dto @extend(SignInRequest)",
            "    fields:",
            "      deviceId: string(100)",
            "  AppDevice:",
            "    meta: dto",
            "    fields:",
            "      deviceId: string(100)",
            "  AppTablet:",
            "    meta: dto @extend(AppDevice)",
            "    fields:",
            "      screen: string(20)",
            "");

    /** Issue 483: a relation to another domain's entity, held by the parent of a JOINED hierarchy. */
    private static final String ACCOUNT = String.join(
            "\n",
            "entity:",
            "  Role:",
            "    meta: entity @expose",
            "    fields:",
            "      roleId: string(15) @id",
            "      roleNm: string(50)",
            "  Member:",
            "    meta: entity @expose",
            "    fields:",
            "      memberId: string(15) @id",
            "      memberNm: string(50)",
            "");

    /** Issue 483: the parent's relation and embedded value, both with @dtype, inherited by Customer. */
    private static final String SHOP = String.join(
            "\n",
            "entity:",
            "  Address:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      zipCode: string(6)",
            "      street: string(100)",
            "  Party:",
            "    meta: entity @expose @jpa:Inheritance(strategy = InheritanceType.JOINED)",
            "    fields:",
            "      partyId: string(15) @id",
            "      name: string(50)",
            "      role: Role @dtype(RoleDTO)",
            "      homeAddr: Address @Embedded @dtype(AddressDTO)",
            "  Customer:",
            "    meta: entity @extend(Party) @expose",
            "    fields:",
            "      grade: string(10)",
            // The same through @rollup(entity=Payment), without @extend or a key of its own (issue 478).
            "  Payment:",
            "    meta: entity",
            "    fields:",
            "      paymentId: string(15) @id",
            "      payer: Member @dtype(MemberDTO) @search(eq)",
            "  CardPayment:",
            "    meta: entity @expose @rollup(entity=Payment)",
            "    fields:",
            "      cardNo: string(20)",
            "");

    private static final List<File> projects = new ArrayList<File>();

    private static File java;
    private static File kotlin;

    /** The generator's model context is static: the domains of these runs are not left there for later tests. */
    private static final String[] CONTEXT = {"STATIC_DOMAIN_MAP", "context", "tmpCtx"};

    private static Object[] savedContext;

    @BeforeAll
    static void generate() throws Exception {
        savedContext = saveContext();
        java = run("elcore-dtoparent-java", "java");
        kotlin = run("elcore-dtoparent-kt", "kotlin");
    }

    @AfterAll
    static void clean() throws Exception {
        restoreContext(savedContext);
        SpecFactory.valueObjectsInDto(false);
        for (File project : projects) delete(project);
    }

    @Test
    public void theCleanOutputImportsAParentOfAnotherDomain() throws Exception {
        String dto = found(java, "AppSignInRequest.java");
        assertTrue(dto.contains("extends SignInRequest"), dto);
        assertTrue(dto.contains("import io.acme.auth.dto.SignInRequest;"), dto);
    }

    @Test
    public void kotlinImportsAParentOfAnotherDomain() throws Exception {
        String dto = found(kotlin, "AppSignInRequest.kt");
        assertTrue(dto.contains("SignInRequest()"), dto);
        assertTrue(dto.contains("import io.acme.auth.dto.SignInRequest"), dto);
    }

    @Test
    public void aParentOfTheSameDomainIsNotImported() throws Exception {
        String dto = found(java, "AppTablet.java");
        assertTrue(dto.contains("extends AppDevice"), dto);
        assertFalse(dto.contains("import io.acme.app.dto.AppDevice"), dto);
        String kt = found(kotlin, "AppTablet.kt");
        assertFalse(kt.contains("import io.acme.app.dto.AppDevice"), kt);
    }

    /**
     * Issue 483: the fields an @extend child inherits from a parent with @dtype. The child's DTO declares
     * them with their @dtype and imports that type - RoleDTO from the account domain's DTOs, AddressDTO of
     * its own package - where it imported the entities and left RoleDTO unresolved.
     */
    @Test
    public void aChildDtoImportsTheDtoTypeOfAnInheritedField() throws Exception {
        String dto = found(java, "CustomerDTO.java");
        assertTrue(dto.contains("private RoleDTO role;"), dto);
        assertTrue(dto.contains("private AddressDTO homeAddr;"), dto);
        assertTrue(dto.contains("import io.acme.account.dto.RoleDTO;"), dto);
        assertFalse(dto.contains("import io.acme.account.domain.model.Role;"), dto);
        assertFalse(dto.contains("import io.acme.shop.domain.model.Address;"), dto);
        // The parent's own DTO imports its relation's DTO, as it did.
        String parent = found(java, "PartyDTO.java");
        assertTrue(parent.contains("private RoleDTO role;"), parent);
        assertTrue(parent.contains("import io.acme.account.dto.RoleDTO;"), parent);
    }

    /**
     * Issue 483: the child's search DTO holds the inherited relation and value with the model's types, as
     * 2.x writes them - what the mapper's toSpec reads. The parent's own search DTO keeps its flattened key.
     */
    @Test
    public void aChildSearchDtoKeepsTheModelTypeOfAnInheritedField() throws Exception {
        String search = found(java, "CustomerSrchDTO.java");
        assertTrue(search.contains("private Role role;"), search);
        assertTrue(search.contains("private Address homeAddr;"), search);
        assertFalse(search.contains("RoleDTO"), search);
        assertFalse(search.contains("AddressDTO"), search);
        assertTrue(search.contains("import io.acme.account.domain.model.Role;"), search);
        assertTrue(search.contains("import io.acme.shop.domain.model.Address;"), search);
        String mapper = found(java, "ShopMapper.java");
        assertTrue(mapper.contains("Role role = searchDTO.getRole();"), mapper);
        assertTrue(mapper.contains("Address homeAddr = searchDTO.getHomeAddr();"), mapper);
        String parent = found(java, "PartySrchDTO.java");
        assertTrue(parent.contains("private String roleRoleId;"), parent);
        assertFalse(parent.contains(" role;"), parent);
        assertFalse(parent.contains(" homeAddr;"), parent);
    }

    /** Issue 483 in Kotlin: the same declarations and imports. */
    @Test
    public void kotlinChildDtosImportWhatTheyDeclare() throws Exception {
        String dto = found(kotlin, "CustomerDTO.kt");
        assertTrue(dto.contains("var role: RoleDTO? = null"), dto);
        assertTrue(dto.contains("var homeAddr: AddressDTO? = null"), dto);
        assertTrue(dto.contains("import io.acme.account.dto.RoleDTO"), dto);
        assertFalse(dto.contains("import io.acme.account.domain.model.Role"), dto);
        assertFalse(dto.contains("import io.acme.shop.domain.model.Address"), dto);
        String search = found(kotlin, "CustomerSrchDTO.kt");
        assertTrue(search.contains("var role: Role? = null"), search);
        assertTrue(search.contains("var homeAddr: Address? = null"), search);
        assertFalse(search.contains("RoleDTO"), search);
        assertTrue(search.contains("import io.acme.account.domain.model.Role"), search);
        assertTrue(search.contains("import io.acme.shop.domain.model.Address"), search);
    }

    /**
     * A @rollup(entity=Payment) entity without @extend or a key of its own has Payment's fields, as it
     * extends Payment (issue 478): its search DTO holds Payment's payer with the model's type, as the
     * mapper's toSpec reads it, and its DTO imports the MemberDTO it declares - in Java and Kotlin.
     */
    @Test
    public void aRolledUpEntityKeepsTheModelTypeOfItsTargetsField() throws Exception {
        String search = found(java, "CardPaymentSrchDTO.java");
        assertTrue(search.contains("private Member payer;"), search);
        assertFalse(search.contains("MemberDTO"), search);
        assertTrue(search.contains("import io.acme.account.domain.model.Member;"), search);
        assertTrue(found(java, "ShopMapper.java").contains("Member payer = searchDTO.getPayer();"));
        String dto = found(java, "CardPaymentDTO.java");
        assertTrue(dto.contains("private MemberDTO payer;"), dto);
        assertTrue(dto.contains("import io.acme.account.dto.MemberDTO;"), dto);
        String kt = found(kotlin, "CardPaymentSrchDTO.kt");
        assertTrue(kt.contains("var payer: Member? = null"), kt);
        assertTrue(kt.contains("import io.acme.account.domain.model.Member"), kt);
    }

    /** Saves the generator's static model context, maps copied. */
    private static Object[] saveContext() throws Exception {
        Object[] saved = new Object[CONTEXT.length];
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            Object value = f.get(null);
            saved[i] = value instanceof java.util.Map
                    ? new java.util.HashMap<Object, Object>((java.util.Map<?, ?>) value)
                    : value;
        }
        return saved;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void restoreContext(Object[] saved) throws Exception {
        if (saved == null) return;
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            if (saved[i] instanceof java.util.Map) {
                java.util.Map map = (java.util.Map) f.get(null);
                map.clear();
                map.putAll((java.util.Map) saved[i]);
            } else {
                f.set(null, saved[i]);
            }
        }
    }

    private static File run(String name, String language) throws Exception {
        File project = Files.createTempDirectory(name).toFile();
        projects.add(project);
        domain(project, "auth", AUTH);
        domain(project, "app", APP);
        domain(project, "account", ACCOUNT);
        domain(project, "shop", SHOP);

        String[] keys = {"elasticore.base.path", "elasticore.architecture", "elasticore.language",
                "elasticore.rules.force", "elasticore.rules.v3", "elasticore.rules.ts"};
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "layered");
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty("elasticore.rules.v3", "true");
            assertEquals(0, RulesGenRunner.run(new String[0]), "the run failed: " + project);
        } finally {
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
        return project;
    }

    private static void domain(File project, String name, String model) throws IOException {
        File dir = new File(project, "src/main/resources/blueprint/" + name);
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(new File(dir, "env.yml").toPath(), String.join("\n",
                "elasticore:", "  enable: true", "  config:", "    domainName: " + name, "    framework: springboot",
                "    mode: jpa", "    j2ee: jakarta", "  namespace:", "    base: io.acme." + name,
                "    dto: io.acme." + name + ".dto", "")
                .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8);
    }

    private static void collect(File dir, String fileName, List<File> hits) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) collect(child, fileName, hits);
            else if (child.getName().equals(fileName)) hits.add(child);
        }
    }

    private static void delete(File project) throws IOException {
        if (project == null || !project.exists()) return;
        Files.walkFileTree(project.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
