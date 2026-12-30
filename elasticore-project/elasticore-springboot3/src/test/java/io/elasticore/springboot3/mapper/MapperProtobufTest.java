package io.elasticore.springboot3.mapper;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FieldOptions.OptionTargetType;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.Field.Kind;
import com.google.protobuf.Int64Value;
import com.google.protobuf.ListValue;
import com.google.protobuf.Option;
import com.google.protobuf.Timestamp;
import com.google.protobuf.UInt64Value;
import com.google.protobuf.Value;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Mapper.of between a DTO and a protobuf message, as the generated gRPC client calls it (issue 528):
 * an enumeration goes to the other enumeration's constant of the same name, and to null where it has
 * none (protobuf's UNRECOGNIZED); a DTO, or each DTO of a list, becomes the message of its field
 * through the message's newBuilder() and build(). Protobuf's own messages stand in for generated
 * ones: DescriptorProtos (proto2), and Field (proto3, whose enum has UNRECOGNIZED).
 */
@ExtendWith(OutputCaptureExtension.class)
public class MapperProtobufTest {

    /** An enumeration with a code, as @json(code) writes one: protobuf's names, codes that are none of them. */
    public enum LabelDto {
        LABEL_OPTIONAL("O"),
        LABEL_REQUIRED("Q"),
        LABEL_REPEATED("R"),
        /** Protobuf's Label has no constant of this name. */
        LABEL_PACKED("P");

        private final String code;

        LabelDto(String code) {
            this.code = code;
        }

        public String getCode() {
            return code;
        }
    }

    public static class FieldDto {
        private String name;
        private int number;
        private LabelDto label;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public int getNumber() {
            return number;
        }

        public void setNumber(int number) {
            this.number = number;
        }

        public LabelDto getLabel() {
            return label;
        }

        public void setLabel(LabelDto label) {
            this.label = label;
        }
    }

    public static class OptionsDto {
        private Boolean deprecated;

        public Boolean getDeprecated() {
            return deprecated;
        }

        public void setDeprecated(Boolean deprecated) {
            this.deprecated = deprecated;
        }
    }

    public static class MessageDto {
        private String name;
        private List<FieldDto> field;
        private OptionsDto options;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public List<FieldDto> getField() {
            return field;
        }

        public void setField(List<FieldDto> field) {
            this.field = field;
        }

        public OptionsDto getOptions() {
            return options;
        }

        public void setOptions(OptionsDto options) {
            this.options = options;
        }
    }

    public enum TargetDto {
        TARGET_TYPE_MESSAGE,
        TARGET_TYPE_FIELD,
        /** OptionTargetType has no constant of this name. */
        TARGET_TYPE_PORT
    }

    public static class FieldOptionsDto {
        private List<TargetDto> targets;

        public List<TargetDto> getTargets() {
            return targets;
        }

        public void setTargets(List<TargetDto> targets) {
            this.targets = targets;
        }
    }

    /** Some of the names of protobuf's Field.Kind. */
    public enum KindDto {
        TYPE_STRING,
        TYPE_INT32,
        /** Field.Kind has no constant of this name. */
        TYPE_DECIMAL
    }

    public static class TypedFieldDto {
        private String name;
        private KindDto kind;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public KindDto getKind() {
            return kind;
        }

        public void setKind(KindDto kind) {
            this.kind = kind;
        }
    }

    /** A setter that takes the message's Builder, as a protobuf builder's setOptions(MessageOptions.Builder). */
    public static class OptionsBuilderTarget {
        private MessageOptions options;

        public MessageOptions getOptions() {
            return options;
        }

        public void setOptions(MessageOptions.Builder builder) {
            this.options = builder.build();
        }
    }

    /** A builder of the gRPC style with only addXxx(Item) for its list, no addAllXxx. */
    public static class AddOnlyTarget {
        private final List<FieldDescriptorProto> added = new ArrayList<>();

        public List<FieldDescriptorProto> getAdded() {
            return added;
        }

        public AddOnlyTarget addField(FieldDescriptorProto field) {
            added.add(field);
            return this;
        }
    }

    /** Another enumeration with names of LabelDto, for a mapping between two DTOs. */
    public enum OtherLabel {
        LABEL_OPTIONAL,
        LABEL_REQUIRED
    }

    public static class OtherFieldDto {
        private OtherLabel label;

        public OtherLabel getLabel() {
            return label;
        }

        public void setLabel(OtherLabel label) {
            this.label = label;
        }
    }

    /** A list setter with a wildcard, as Kotlin writes one for a list of an open class. */
    public static class WildcardListDto {
        private List<FieldDto> field;

        public List<FieldDto> getField() {
            return field;
        }

        public void setField(List<? extends FieldDto> field) {
            this.field = new ArrayList<>(field);
        }
    }

    /** Option's value is an Any; here it is a plain text. */
    public static class OptionDto {
        private String name;
        private String value;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }
    }

    public static class CountDto {
        private Long count;

        public Long getCount() {
            return count;
        }

        public void setCount(Long count) {
            this.count = count;
        }
    }

    /** A setter that takes a message of protobuf's own, as a builder's setCount(Int64Value). */
    public static class CountTarget {
        private Int64Value count;

        public Int64Value getCount() {
            return count;
        }

        public void setCount(Int64Value count) {
            this.count = count;
        }
    }

    /** An enumeration whose constants have bodies, so each is of a class of its own. */
    public enum Op {
        PLUS {
            @Override
            int apply(int a, int b) {
                return a + b;
            }
        },
        MINUS {
            @Override
            int apply(int a, int b) {
                return a - b;
            }
        };

        abstract int apply(int a, int b);
    }

    public static class OpDto {
        private Op op;

        public Op getOp() {
            return op;
        }

        public void setOp(Op op) {
            this.op = op;
        }
    }

    /** A class that holds the message itself. */
    public static class OptionsHolder {
        private MessageOptions options;

        public MessageOptions getOptions() {
            return options;
        }

        public void setOptions(MessageOptions options) {
            this.options = options;
        }
    }

    /** For ListValue's repeated Value: a list of plain texts. */
    public static class ValuesDto {
        private List<String> values;

        public List<String> getValues() {
            return values;
        }

        public void setValues(List<String> values) {
            this.values = values;
        }
    }

    /** A value class outside the JDK, as a date library's: no property of a Timestamp's name. */
    public static class Moment {
        private final long millis;

        public Moment(long millis) {
            this.millis = millis;
        }

        public long getMillis() {
            return millis;
        }
    }

    public static class MomentDto {
        private Moment createdAt;

        public Moment getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(Moment createdAt) {
            this.createdAt = createdAt;
        }
    }

    public static class MomentTarget {
        private Timestamp createdAt;

        public Timestamp getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(Timestamp createdAt) {
            this.createdAt = createdAt;
        }
    }

    public static class RowsDto {
        private List<Map<String, Object>> rows;

        public List<Map<String, Object>> getRows() {
            return rows;
        }

        public void setRows(List<Map<String, Object>> rows) {
            this.rows = rows;
        }
    }

    /** A wildcard whose bound is generic itself, as Kotlin writes for a List<Map<String, Any>>. */
    public static class WildcardRowsDto {
        private List<Map<String, ?>> rows;

        public List<Map<String, ?>> getRows() {
            return rows;
        }

        public void setRows(List<? extends Map<String, ?>> rows) {
            this.rows = new ArrayList<>(rows);
        }
    }

    public static class KindsDto {
        private List<KindDto> kind;

        public List<KindDto> getKind() {
            return kind;
        }

        public void setKind(List<KindDto> kind) {
            this.kind = kind;
        }
    }

    /** A builder of the gRPC style with only addXxx(Item) for an enum list, which refuses null as protobuf's do. */
    public static class AddOnlyKindTarget {
        private final List<Kind> added = new ArrayList<>();

        public List<Kind> getAdded() {
            return added;
        }

        public AddOnlyKindTarget addKind(Kind kind) {
            if (kind == null) {
                throw new NullPointerException();
            }
            added.add(kind);
            return this;
        }
    }

    /** A class whose property is a message's Builder. */
    public static class OptionsBuilderHolder {
        private MessageOptions.Builder options;

        public MessageOptions.Builder getOptions() {
            return options;
        }

        public void setOptions(MessageOptions.Builder options) {
            this.options = options;
        }
    }

    public static class ValueBuilderHolder {
        private Value.Builder value;

        public Value.Builder getValue() {
            return value;
        }

        public void setValue(Value.Builder value) {
            this.value = value;
        }
    }

    public static class ValueHolder {
        private Value value;

        public Value getValue() {
            return value;
        }

        public void setValue(Value value) {
            this.value = value;
        }
    }

    public static class Int64Holder {
        private Int64Value count;

        public Int64Value getCount() {
            return count;
        }

        public void setCount(Int64Value count) {
            this.count = count;
        }
    }

    public static class UInt64Target {
        private UInt64Value count;

        public UInt64Value getCount() {
            return count;
        }

        public void setCount(UInt64Value count) {
            this.count = count;
        }
    }

    private static FieldDto field(String name, int number, LabelDto label) {
        FieldDto field = new FieldDto();
        field.setName(name);
        field.setNumber(number);
        field.setLabel(label);
        return field;
    }

    private static OptionsDto options(boolean deprecated) {
        OptionsDto options = new OptionsDto();
        options.setDeprecated(deprecated);
        return options;
    }

    @Test
    public void aDtoEnumGoesToTheProtobufConstantOfTheSameName() {
        FieldDescriptorProto.Builder builder = FieldDescriptorProto.newBuilder();

        Mapper.of(field("lines", 2, LabelDto.LABEL_REPEATED), builder).execute();

        // By the name: the code "R" names no constant of Label.
        assertEquals(Label.LABEL_REPEATED, builder.build().getLabel());
    }

    @Test
    public void aProtobufEnumGoesToTheDtoConstantOfTheSameName() {
        FieldDescriptorProto message = FieldDescriptorProto.newBuilder()
                .setName("orderNo")
                .setNumber(1)
                .setLabel(Label.LABEL_REQUIRED)
                .build();

        FieldDto dto = Mapper.of(message, FieldDto.class).execute();

        assertEquals("orderNo", dto.getName());
        assertEquals(LabelDto.LABEL_REQUIRED, dto.getLabel());
    }

    @Test
    public void aProto3EnumGoesBothWays() {
        TypedFieldDto dto = new TypedFieldDto();
        dto.setName("qty");
        dto.setKind(KindDto.TYPE_INT32);

        com.google.protobuf.Field.Builder builder = com.google.protobuf.Field.newBuilder();
        Mapper.of(dto, builder).execute();
        assertEquals(Kind.TYPE_INT32, builder.getKind());

        TypedFieldDto back = Mapper.of(builder.build(), TypedFieldDto.class).execute();
        assertEquals("qty", back.getName());
        assertEquals(KindDto.TYPE_INT32, back.getKind());
    }

    @Test
    public void anUnrecognizedProtobufConstantBecomesNull() {
        com.google.protobuf.Field message = com.google.protobuf.Field.newBuilder()
                .setName("note")
                .setKindValue(99)
                .build();
        assertEquals(Kind.UNRECOGNIZED, message.getKind());
        TypedFieldDto dto = new TypedFieldDto();
        dto.setKind(KindDto.TYPE_STRING);

        Mapper.of(message, dto).execute();

        assertEquals("note", dto.getName());
        assertNull(dto.getKind());
    }

    @Test
    public void aDtoConstantTheProtobufEnumLacksLeavesTheFieldUnset() {
        FieldDescriptorProto.Builder builder = FieldDescriptorProto.newBuilder();

        Mapper.of(field("tags", 3, LabelDto.LABEL_PACKED), builder).execute();

        FieldDescriptorProto message = builder.build();
        assertEquals("tags", message.getName());
        assertFalse(message.hasLabel());
    }

    @Test
    public void aListOfDtosBecomesTheRepeatedMessage() throws Exception {
        MessageDto dto = new MessageDto();
        dto.setName("PlaceOrderReq");
        dto.setField(Arrays.asList(
                field("orderNo", 1, LabelDto.LABEL_REQUIRED), field("lines", 2, LabelDto.LABEL_REPEATED)));

        DescriptorProto.Builder builder = DescriptorProto.newBuilder();
        Mapper.of(dto, builder).execute();
        // Written and read back: a DTO left in the list fails here, as it fails a gRPC call.
        DescriptorProto message = DescriptorProto.parseFrom(builder.build().toByteArray());

        assertEquals("PlaceOrderReq", message.getName());
        assertEquals(2, message.getFieldCount());
        assertEquals("orderNo", message.getField(0).getName());
        assertEquals(1, message.getField(0).getNumber());
        assertEquals(Label.LABEL_REQUIRED, message.getField(0).getLabel());
        assertEquals("lines", message.getField(1).getName());
        assertEquals(2, message.getField(1).getNumber());
        assertEquals(Label.LABEL_REPEATED, message.getField(1).getLabel());
    }

    @Test
    public void theRepeatedMessageBecomesAListOfDtos() {
        DescriptorProto message = DescriptorProto.newBuilder()
                .setName("PlaceOrderReq")
                .addField(FieldDescriptorProto.newBuilder()
                        .setName("orderNo")
                        .setNumber(1)
                        .setLabel(Label.LABEL_REQUIRED))
                .addField(FieldDescriptorProto.newBuilder()
                        .setName("lines")
                        .setNumber(2)
                        .setLabel(Label.LABEL_REPEATED))
                .build();

        MessageDto dto = Mapper.of(message, MessageDto.class).execute();

        List<?> items = dto.getField();
        assertEquals(2, items.size());
        assertInstanceOf(FieldDto.class, items.get(0));
        assertEquals("orderNo", dto.getField().get(0).getName());
        assertEquals(1, dto.getField().get(0).getNumber());
        assertEquals(LabelDto.LABEL_REQUIRED, dto.getField().get(0).getLabel());
        assertEquals("lines", dto.getField().get(1).getName());
        assertEquals(LabelDto.LABEL_REPEATED, dto.getField().get(1).getLabel());
    }

    @Test
    public void aListOfEnumsGoesBothWaysByName() {
        FieldOptionsDto dto = new FieldOptionsDto();
        dto.setTargets(Arrays.asList(TargetDto.TARGET_TYPE_MESSAGE, TargetDto.TARGET_TYPE_FIELD));

        FieldOptions.Builder builder = FieldOptions.newBuilder();
        Mapper.of(dto, builder).execute();
        FieldOptions message = builder.build();
        assertEquals(
                Arrays.asList(OptionTargetType.TARGET_TYPE_MESSAGE, OptionTargetType.TARGET_TYPE_FIELD),
                message.getTargetsList());

        FieldOptionsDto back = Mapper.of(message, FieldOptionsDto.class).execute();
        assertEquals(dto.getTargets(), back.getTargets());
    }

    @Test
    public void aNestedDtoBecomesTheMessageOfItsField() {
        MessageDto dto = new MessageDto();
        dto.setName("PlaceOrderReq");
        dto.setOptions(options(true));

        DescriptorProto.Builder builder = DescriptorProto.newBuilder();
        Mapper.of(dto, builder).execute();
        DescriptorProto message = builder.build();
        assertTrue(message.getOptions().getDeprecated());

        MessageDto back = Mapper.of(message, MessageDto.class).execute();
        assertTrue(back.getOptions().getDeprecated());
    }

    @Test
    public void aSetterThatTakesTheBuilderGetsOneFilledIn() {
        MessageDto dto = new MessageDto();
        dto.setOptions(options(true));
        OptionsBuilderTarget target = new OptionsBuilderTarget();

        Mapper.of(dto, target).execute();

        assertTrue(target.getOptions().getDeprecated());
    }

    @Test
    public void anAddOnlyTargetGetsEachItemAsAMessage() {
        MessageDto dto = new MessageDto();
        dto.setField(Arrays.asList(
                field("orderNo", 1, LabelDto.LABEL_REQUIRED), field("lines", 2, LabelDto.LABEL_REPEATED)));
        AddOnlyTarget target = new AddOnlyTarget();

        Mapper.of(dto, target).execute();

        assertEquals(2, target.getAdded().size());
        assertEquals("orderNo", target.getAdded().get(0).getName());
        assertEquals(Label.LABEL_REQUIRED, target.getAdded().get(0).getLabel());
        assertEquals("lines", target.getAdded().get(1).getName());
        assertEquals(Label.LABEL_REPEATED, target.getAdded().get(1).getLabel());
    }

    @Test
    public void aNullListOrEnumAddsNothingAndAnEmptyListStaysEmpty() {
        MessageDto dto = new MessageDto();
        dto.setName("PlaceOrderReq");
        DescriptorProto.Builder builder = DescriptorProto.newBuilder();
        Mapper.of(dto, builder).execute();
        DescriptorProto message = builder.build();
        assertEquals(0, message.getFieldCount());
        assertFalse(message.hasOptions());

        dto.setField(new ArrayList<>());
        builder = DescriptorProto.newBuilder();
        Mapper.of(dto, builder).execute();
        assertEquals(0, builder.build().getFieldCount());

        FieldDescriptorProto.Builder fieldBuilder = FieldDescriptorProto.newBuilder();
        Mapper.of(field("orderNo", 1, null), fieldBuilder).execute();
        assertFalse(fieldBuilder.build().hasLabel());
    }

    @Test
    public void betweenTwoDtosAnEnumGoesToTheOtherEnumByNameToo() {
        OtherFieldDto target = Mapper.of(field("orderNo", 1, LabelDto.LABEL_REQUIRED), OtherFieldDto.class)
                .execute();
        assertEquals(OtherLabel.LABEL_REQUIRED, target.getLabel());

        Mapper.of(field("tags", 3, LabelDto.LABEL_PACKED), target).execute();
        assertNull(target.getLabel());
    }

    @Test
    public void aNullInAListIsLeftOut() {
        FieldOptionsDto dto = new FieldOptionsDto();
        dto.setTargets(Arrays.asList(
                TargetDto.TARGET_TYPE_MESSAGE, TargetDto.TARGET_TYPE_PORT, null, TargetDto.TARGET_TYPE_FIELD));
        FieldOptions.Builder builder = FieldOptions.newBuilder();
        Mapper.of(dto, builder).execute();
        // A protobuf builder's addAllTargets stops at a null; a constant with no counterpart is one.
        assertEquals(
                Arrays.asList(OptionTargetType.TARGET_TYPE_MESSAGE, OptionTargetType.TARGET_TYPE_FIELD),
                builder.build().getTargetsList());

        MessageDto messageDto = new MessageDto();
        messageDto.setField(Arrays.asList(field("orderNo", 1, null), null, field("lines", 2, null)));
        DescriptorProto.Builder messageBuilder = DescriptorProto.newBuilder();
        Mapper.of(messageDto, messageBuilder).execute();
        // addAllField takes none of a list that holds a null.
        assertEquals(2, messageBuilder.build().getFieldCount());
    }

    @Test
    public void aListSetterWithAWildcardGetsDtosToo() {
        DescriptorProto message = DescriptorProto.newBuilder()
                .addField(FieldDescriptorProto.newBuilder().setName("orderNo").setLabel(Label.LABEL_REQUIRED))
                .build();

        WildcardListDto dto = Mapper.of(message, WildcardListDto.class).execute();

        List<?> items = dto.getField();
        assertEquals(1, items.size());
        assertInstanceOf(FieldDto.class, items.get(0));
        assertEquals("orderNo", dto.getField().get(0).getName());
        assertEquals(LabelDto.LABEL_REQUIRED, dto.getField().get(0).getLabel());
    }

    @Test
    public void aJdkValueIsNotMadeIntoAMessage() {
        OptionDto dto = new OptionDto();
        dto.setName("opt");
        dto.setValue("hello");
        Option.Builder builder = Option.newBuilder();

        Mapper.of(dto, builder).execute();

        Option message = builder.build();
        assertEquals("opt", message.getName());
        assertFalse(message.hasValue());

        CountDto count = new CountDto();
        count.setCount(7L);
        CountTarget target = Mapper.of(count, CountTarget.class).execute();
        assertNull(target.getCount());
    }

    @Test
    public void withSkipNullAConstantWithNoCounterpartKeepsTheTargetsValue() {
        OtherFieldDto target = new OtherFieldDto();
        target.setLabel(OtherLabel.LABEL_OPTIONAL);

        Mapper.of(field("tags", 3, LabelDto.LABEL_PACKED), target)
                .skipNull(true)
                .execute();

        assertEquals(OtherLabel.LABEL_OPTIONAL, target.getLabel());
    }

    @Test
    public void anEnumConstantWithABodyIsCopied() {
        OpDto dto = new OpDto();
        dto.setOp(Op.MINUS);

        OpDto copy = Mapper.of(dto, OpDto.class).execute();

        assertEquals(Op.MINUS, copy.getOp());
    }

    @Test
    public void aMapRowGoesToTheOtherEnumByName() {
        // As JoinSpec.findAll(em, dtoClass) maps the rows of its query.
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", LabelDto.LABEL_REQUIRED);

        List<OtherFieldDto> dtos =
                Mapper.of(Arrays.asList(row), OtherFieldDto.class).toList();

        assertEquals(OtherLabel.LABEL_REQUIRED, dtos.get(0).getLabel());
    }

    @Test
    public void aMessageGoesIntoASetterOfItsBuilderAsItIs() {
        MessageOptions options = MessageOptions.newBuilder().setDeprecated(true).build();
        OptionsHolder holder = new OptionsHolder();
        holder.setOptions(options);

        OptionsBuilderTarget target =
                Mapper.of(holder, new OptionsBuilderTarget()).execute();
        // Copied by name it would mark every field present.
        assertEquals(options, target.getOptions());

        // A builder of the same message, whichever of its two setOptions the mapper keeps.
        DescriptorProto source = DescriptorProto.newBuilder()
                .setName("PlaceOrderReq")
                .setOptions(options)
                .build();
        DescriptorProto.Builder builder = DescriptorProto.newBuilder();
        Mapper.of(source, builder).execute();
        assertEquals(options, builder.build().getOptions());
    }

    @Test
    public void aJdkValueInARepeatedMessageLeavesItEmptyWithTheWarning(CapturedOutput output) {
        ValuesDto dto = new ValuesDto();
        dto.setValues(Arrays.asList("a", "b"));
        ListValue.Builder builder = ListValue.newBuilder();

        Mapper.of(dto, builder).execute();

        assertEquals(0, builder.getValuesCount());
        assertTrue(output.getAll().contains("Failed to copy field values -> values"), output.getAll());
    }

    @Test
    public void aValueWithNoPropertyOfTheMessageIsNotMadeIntoOne() {
        MomentDto dto = new MomentDto();
        dto.setCreatedAt(new Moment(1000L));

        MomentTarget target = Mapper.of(dto, MomentTarget.class).execute();

        assertNull(target.getCreatedAt());

        // A DTO with a property of the message's name is made into one, though the property is null.
        MessageDto withEmptyOptions = new MessageDto();
        withEmptyOptions.setOptions(new OptionsDto());
        DescriptorProto.Builder builder = DescriptorProto.newBuilder();
        Mapper.of(withEmptyOptions, builder).execute();
        assertTrue(builder.build().hasOptions());
    }

    @Test
    public void aWildcardWithAGenericBoundKeepsTheItems() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("orderNo", "A-1");
        row.put("qty", 2);
        RowsDto source = new RowsDto();
        source.setRows(Arrays.asList(row));

        WildcardRowsDto target = Mapper.of(source, WildcardRowsDto.class).execute();

        assertSame(row, target.getRows().get(0));
    }

    @Test
    public void anAddOnlyTargetLeavesOutAConstantWithNoCounterpart() {
        KindsDto dto = new KindsDto();
        dto.setKind(Arrays.asList(KindDto.TYPE_STRING, KindDto.TYPE_DECIMAL, KindDto.TYPE_INT32));
        AddOnlyKindTarget target = new AddOnlyKindTarget();

        Mapper.of(dto, target).execute();

        assertEquals(Arrays.asList(Kind.TYPE_STRING, Kind.TYPE_INT32), target.getAdded());
    }

    @Test
    public void aBuilderOfTheMessageGoesInBuilt() {
        OptionsBuilderHolder holder = new OptionsBuilderHolder();
        holder.setOptions(MessageOptions.newBuilder().setDeprecated(true));

        OptionsHolder target = Mapper.of(holder, OptionsHolder.class).execute();

        // Copied by name it would mark every field present.
        assertEquals(MessageOptions.newBuilder().setDeprecated(true).build(), target.getOptions());

        ValueBuilderHolder valueHolder = new ValueBuilderHolder();
        valueHolder.setValue(Value.newBuilder().setNumberValue(2.5));
        ValueHolder valueTarget = Mapper.of(valueHolder, ValueHolder.class).execute();
        // Copied by name, the oneof would hold whichever member the mapper happened to set last.
        assertEquals(Value.newBuilder().setNumberValue(2.5).build(), valueTarget.getValue());
    }

    @Test
    public void aMessageOfAnotherClassIsNotCopiedByName() {
        Int64Holder holder = new Int64Holder();
        holder.setCount(Int64Value.of(7L));

        UInt64Target target = Mapper.of(holder, UInt64Target.class).execute();

        assertNull(target.getCount());
    }
}
