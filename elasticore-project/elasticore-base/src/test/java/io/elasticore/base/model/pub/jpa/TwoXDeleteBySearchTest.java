package io.elasticore.base.model.pub.jpa;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.extract.FileBasedSourceFileAccessFactory;
import io.elasticore.base.extract.ModelExtractor;
import io.elasticore.base.model.pub.rules.RulesConfig;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/**
 * The delete by search the 2.x generator itself writes - what a build with {@code output = 'v2'} runs. Spring Data JPA 4
 * has no delete(Specification), so on Spring Boot 4 the CoreService did not compile (issue 567): the rule engine's
 * 2.x-compatible output removed the rows it reads, the 2.x generator did not.
 */
public class TwoXDeleteBySearchTest {

    @Test
    public void onBoot4TheRowsAreReadAndRemoved() throws Exception {
        String service = orderCoreService("4.1.2");
        assertFalse(service.contains(".delete(specification)"), service);
        assertTrue(
                service.contains("        List<Order> rows = helper.getOrder().findAll(specification);\n"
                        + "        helper.getOrder().deleteAll(rows);\n"
                        + "        return rows.size();\n    }"),
                service);
        assertFalse(service.contains("print-"), service);
    }

    @Test
    public void onBoot3TheBulkDeleteStays() throws Exception {
        String service = orderCoreService(null);
        assertTrue(service.contains("        return helper.getOrder().delete(specification);\n    }"), service);
        assertFalse(service.contains("deleteAll(rows)"), service);
        assertFalse(service.contains("print-"), service);
    }

    /** OrderCoreService as the 2.x generator writes it for this version of Spring Boot (null: none said). */
    private static String orderCoreService(String springBoot) throws Exception {
        File project = Files.createTempDirectory("elcore-2x-delete").toFile();
        String basePath = System.getProperty("elasticore.base.path");
        String boot = System.getProperty(RulesConfig.PROP_SPRING_BOOT);
        Object[] context = TwoXBoundTest.saveContext();
        try {
            File dir = new File(project, "src/main/resources/blueprint/order");
            assertTrue(new File(dir, "model").mkdirs());
            write(
                    new File(dir, "env.yml"),
                    "elasticore:",
                    "  enable: true",
                    "  config:",
                    "    domainName: order",
                    "    framework: springboot",
                    "    mode: jpa",
                    "    j2ee: jakarta",
                    "  namespace:",
                    "    entity: com.acme.order.entity",
                    "    dto: com.acme.order.dto",
                    "    repository: com.acme.order.repository",
                    "    service: com.acme.order.service",
                    "    control: com.acme.order.controller");
            write(
                    new File(dir, "model/model.yml"),
                    "entity:",
                    "  Order:",
                    "    meta: entity @dto @expose",
                    "    fields:",
                    "      orderId: string(40) @id",
                    "      title: string(100)");
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            set(RulesConfig.PROP_SPRING_BOOT, springBoot);
            new ModelExtractor(new File(project, "src/main/resources/blueprint").getAbsolutePath())
                    .extract(
                            new FileBasedSourceFileAccessFactory(new File(project, "src/main/java").getAbsolutePath()));
            File service = new File(project, "src/main/java/com/acme/order/service/OrderCoreService.java");
            return new String(Files.readAllBytes(service.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } finally {
            TwoXBoundTest.restoreContext(context);
            set("elasticore.base.path", basePath);
            set(RulesConfig.PROP_SPRING_BOOT, boot);
            TwoXBoundTest.delete(project);
        }
    }

    private static void set(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    private static void write(File file, String... lines) throws Exception {
        Files.write(file.toPath(), (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
    }
}
