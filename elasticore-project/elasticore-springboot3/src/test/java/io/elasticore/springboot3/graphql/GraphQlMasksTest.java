package io.elasticore.springboot3.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import graphql.execution.instrumentation.Instrumentation;
import io.elasticore.springboot3.mask.Mask;
import io.elasticore.springboot3.mask.MaskScope;
import io.elasticore.springboot3.mask.MaskType;
import java.io.File;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.FileSystemResource;
import org.springframework.graphql.ExecutionGraphQlService;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.method.annotation.support.AnnotatedControllerConfigurer;
import org.springframework.graphql.execution.DefaultExecutionGraphQlService;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.graphql.execution.RuntimeWiringConfigurer;
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest;
import org.springframework.stereotype.Controller;

/**
 * GraphQL answers a masked field masked: the schema written from the compiled classes, a query through Spring for
 * GraphQL with the runtime's configuration, the answer read back. The property is read through its getter there, never
 * through the application's JSON.
 */
class GraphQlMasksTest {

    public static class Contact {
        private String fax;

        /** The mask on the getter, as a class of the application's own may write it. */
        @Mask(MaskType.PHONE)
        public String getFax() {
            return fax;
        }
    }

    public static class MemberDTO extends Contact {
        private Long memberId;

        @Mask(MaskType.PHONE)
        private String phone;

        @Mask(MaskType.CARD)
        private Long cardNo;

        @Mask(MaskType.EMAIL)
        private List<String> mails;

        @Mask(MaskType.NAME)
        private String[] names;

        @Mask(MaskType.PHONE)
        private String own;

        @Mask(value = MaskType.PHONE, part = "tel")
        private Address home;

        private List<LineDTO> lines;

        /** The options of issues 355 and 392. */
        @Mask(value = MaskType.DIGITS, tail = 4)
        private String account;

        @Mask(value = MaskType.PHONE, scope = MaskScope.LIST)
        private String desk;

        @Mask(value = MaskType.DIGITS, tail = 2, scope = MaskScope.LIST)
        private Long badge;

        @Mask(value = MaskType.PHONE, scope = MaskScope.LIST, part = "tel")
        private Address office;

        private List<MemberDTO> team;

        public String getAccount() {
            return account;
        }

        public String getDesk() {
            return desk;
        }

        public Long getBadge() {
            return badge;
        }

        public Address getOffice() {
            return office;
        }

        public List<MemberDTO> getTeam() {
            return team;
        }

        public Long getMemberId() {
            return memberId;
        }

        public String getPhone() {
            return phone;
        }

        public Long getCardNo() {
            return cardNo;
        }

        public List<String> getMails() {
            return mails;
        }

        public String[] getNames() {
            return names;
        }

        public String getOwn() {
            return own;
        }

        public Address getHome() {
            return home;
        }

        public List<LineDTO> getLines() {
            return lines;
        }
    }

    public static class Address {
        private String city = "Seoul";
        private String tel = "010-3333-4444";

        public String getCity() {
            return city;
        }

        public String getTel() {
            return tel;
        }
    }

    public static class LineDTO {
        @Mask(MaskType.PHONE)
        private String tel = "010-5555-6666";

        private String label = "l";

        public String getTel() {
            return tel;
        }

        public String getLabel() {
            return label;
        }
    }

    @Controller
    @GraphQlDomain("crm")
    public static class MemberController {

        static final Address HOME = new Address();

        @QueryMapping
        public MemberDTO member() {
            MemberDTO dto = new MemberDTO();
            dto.memberId = 7L;
            dto.phone = "010-1234-5678";
            ((Contact) dto).fax = "02-123-4567";
            dto.cardNo = 1234567890123456L;
            dto.mails = List.of("hong@example.com", "kim@example.com");
            dto.names = new String[] {"Hong"};
            dto.own = "010-1234-5678";
            dto.home = HOME;
            dto.lines = List.of(new LineDTO());
            return dto;
        }

        private static MemberDTO scoped() {
            MemberDTO dto = new MemberDTO();
            dto.account = "110-123-456789";
            dto.desk = "02-123-4567";
            dto.badge = 1234L;
            dto.office = HOME;
            return dto;
        }

        @QueryMapping
        public MemberDTO scopedMember() {
            MemberDTO dto = scoped();
            dto.team = List.of(scoped());
            return dto;
        }

        @QueryMapping
        public List<MemberDTO> scopedMembers() {
            return List.of(scoped());
        }

        @QueryMapping
        public MemberDTO nobody() {
            return new MemberDTO();
        }

        /** The application answers this field itself. */
        @SchemaMapping(typeName = "Member", field = "own")
        public String own(MemberDTO member) {
            return "own: " + member.own;
        }
    }

    @Import({ElastiCoreGraphQlConfiguration.class, MemberController.class})
    static class Application {

        static File schema;

        @Bean
        AnnotatedControllerConfigurer controllers() {
            return new AnnotatedControllerConfigurer();
        }

        @Bean
        ExecutionGraphQlService service(List<RuntimeWiringConfigurer> wirings, List<Instrumentation> instrumentations) {
            GraphQlSource.SchemaResourceBuilder source = GraphQlSource.schemaResourceBuilder();
            for (File f : schema.listFiles()) source.schemaResources(new FileSystemResource(f));
            wirings.forEach(source::configureRuntimeWiring);
            return new DefaultExecutionGraphQlService(
                    source.instrumentation(instrumentations).build());
        }
    }

    @Test
    void aMaskedFieldIsAnsweredMaskedInADtoItsListsAndItsValueObjects(@TempDir File resources) throws Exception {
        assertThat(GraphQlSchemaWriter.write(resources, List.of(MemberController.class)))
                .isEmpty();
        String schema =
                GraphQlSchemaWriter.schemas(List.of(MemberController.class)).get("crm");
        // Asterisks are no number: the masked card number is text, in REST as here.
        assertThat(schema)
                .contains("  cardNo: String\n")
                .contains("  mails: [String]\n")
                .contains("  names: [String]\n")
                .contains("  home: Address\n");

        Application.schema = new File(resources, "graphql");
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Application.class)) {
            assertThat(
                            answer(
                                    context,
                                    "{ member { memberId phone fax cardNo mails names own home { city tel } lines { tel label } } }"))
                    .isEqualTo(Map.of(
                            "member",
                            Map.of(
                                    "memberId",
                                    7L,
                                    "phone",
                                    "010-****-5678",
                                    "fax",
                                    "02-***-4567",
                                    "cardNo",
                                    "1234********3456",
                                    "mails",
                                    List.of("ho**@example.com", "ki*@example.com"),
                                    "names",
                                    List.of("H**g"),
                                    "own",
                                    "own: 010-1234-5678",
                                    "home",
                                    Map.of("city", "Seoul", "tel", "010-****-4444"),
                                    "lines",
                                    List.of(Map.of("tel", "010-****-6666", "label", "l")))));
            // An alias is another name of the answer, not of the field; and what is null stays null.
            assertThat(answer(context, "{ member { number: phone } }"))
                    .isEqualTo(Map.of("member", Map.of("number", "010-****-5678")));
            assertThat(answer(context, "{ nobody { phone mails home { tel } } }")
                            .toString())
                    .isEqualTo("{nobody={phone=null, mails=null, home=null}}");
            // Masked in lists only (MaskScope.LIST): plain in one member's answer, masked in a list at any depth.
            String fields = "account desk badge office { tel }";
            Map<String, Object> plain = Map.of(
                    "account",
                    "***-***-**6789",
                    "desk",
                    "02-123-4567",
                    "badge",
                    "1234",
                    "office",
                    Map.of("tel", "010-3333-4444"));
            Map<String, Object> listed = Map.of(
                    "account",
                    "***-***-**6789",
                    "desk",
                    "02-***-4567",
                    "badge",
                    "**34",
                    "office",
                    Map.of("tel", "010-****-4444"));
            assertThat(answer(context, "{ scopedMember { " + fields + " } }")).isEqualTo(Map.of("scopedMember", plain));
            assertThat(answer(context, "{ scopedMembers { " + fields + " } }"))
                    .isEqualTo(Map.of("scopedMembers", List.of(listed)));
            assertThat(answer(context, "{ scopedMember { team { " + fields + " } } }"))
                    .isEqualTo(Map.of("scopedMember", Map.of("team", List.of(listed))));
            // The value object itself is not changed by being shown.
            assertThat(MemberController.HOME.getTel()).isEqualTo("010-3333-4444");
        }
    }

    private static Map<String, Object> answer(AnnotationConfigApplicationContext context, String document) {
        var response = context.getBean(ExecutionGraphQlService.class)
                .execute(new DefaultExecutionGraphQlRequest(document, null, null, null, "1", null))
                .block();
        assertThat(response.getErrors()).isEmpty();
        return response.getData();
    }
}
