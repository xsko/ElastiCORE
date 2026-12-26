package io.elasticore.springboot3.mongo;

import jakarta.persistence.AttributeConverter;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoConversionContext;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.convert.QueryMapper;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import org.springframework.data.mongodb.core.mapping.MongoPersistentProperty;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

class AttributeValueConverterTest {

    /** An enum as the generator writes one with @db(code): its JPA converter stores the code. */
    enum Status {
        NEW("N"),
        PAID("P") {
            @Override
            public String toString() {
                return "a constant with a body of its own";
            }
        };

        private final String code;

        Status(String code) {
            this.code = code;
        }

        static Status fromCode(String code) {
            for (Status s : values()) if (s.code.equals(code)) return s;
            throw new IllegalArgumentException(code);
        }

        public static class EntityConverter implements AttributeConverter<Status, String> {
            @Override
            public String convertToDatabaseColumn(Status attribute) {
                return attribute == null ? null : attribute.code;
            }

            @Override
            public Status convertToEntityAttribute(String dbData) {
                return dbData == null ? null : fromCode(dbData);
            }
        }
    }

    /** One whose code is a number. */
    enum Pace {
        SLOW,
        FAST;

        public static class EntityConverter implements AttributeConverter<Pace, Integer> {
            @Override
            public Integer convertToDatabaseColumn(Pace attribute) {
                return attribute == null ? null : attribute == SLOW ? 10 : 20;
            }

            @Override
            public Pace convertToEntityAttribute(Integer dbData) {
                return dbData == null ? null : dbData == 10 ? SLOW : FAST;
            }
        }
    }

    /** A value type stored as text, as Money and Quantity are (JpaConverter). */
    static final class Amount {
        final int cents;

        Amount(int cents) {
            this.cents = cents;
        }

        static class JpaConverter implements AttributeConverter<Amount, String> {
            private JpaConverter() {}

            @Override
            public String convertToDatabaseColumn(Amount attribute) {
                return String.valueOf(attribute.cents);
            }

            @Override
            public Amount convertToEntityAttribute(String dbData) {
                return new Amount(Integer.parseInt(dbData));
            }
        }
    }

    /** A row keyed by an enumeration, as the generator writes one: the key names no converter, the field does. */
    static class Row {
        @org.springframework.data.annotation.Id
        Status status;

        @org.springframework.data.convert.ValueConverter(AttributeValueConverter.class)
        Status before;
    }

    static class Paced {
        @org.springframework.data.annotation.Id
        Pace pace;

        @org.springframework.data.convert.ValueConverter(AttributeValueConverter.class)
        Pace before;
    }

    /** The same with the converter on the key too. */
    static class Converted {
        @org.springframework.data.annotation.Id
        @org.springframework.data.convert.ValueConverter(AttributeValueConverter.class)
        Status status;
    }

    /**
     * Why a key names none: Spring Data writes the _id past it and asks through it, so that no query finds the row. The
     * mapping of Spring Data itself, which needs no server.
     */
    @Test
    void anIdIsWrittenPastTheConverterAndAskedThroughIt() {
        MongoCustomConversions conversions = new MongoCustomConversions(Collections.emptyList());
        MongoMappingContext context = new MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingMongoConverter mapping = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
        mapping.setCustomConversions(conversions);
        mapping.afterPropertiesSet();
        QueryMapper queries = new QueryMapper(mapping);

        Row row = new Row();
        row.status = Status.NEW;
        row.before = Status.PAID;
        Document stored = new Document();
        mapping.write(row, stored);
        assertEquals("P", stored.get("before"));
        assertEquals("NEW", stored.get("_id"));
        Document asked = queries.getMappedObject(
                new Document("_id", Status.NEW), context.getRequiredPersistentEntity(Row.class));
        assertEquals(stored.get("_id"), asked.get("_id"));
        Row read = mapping.read(Row.class, stored);
        assertSame(Status.NEW, read.status);
        assertSame(Status.PAID, read.before);

        // The same where the code is a number: the key is the name, any other field the code.
        Paced paced = new Paced();
        paced.pace = Pace.FAST;
        paced.before = Pace.SLOW;
        Document numbered = new Document();
        mapping.write(paced, numbered);
        assertEquals("FAST", numbered.get("_id"));
        assertEquals(10, numbered.get("before"));
        assertEquals(
                "FAST",
                queries.getMappedObject(
                                new Document("_id", Pace.FAST), context.getRequiredPersistentEntity(Paced.class))
                        .get("_id"));
        Paced back = mapping.read(Paced.class, numbered);
        assertSame(Pace.FAST, back.pace);
        assertSame(Pace.SLOW, back.before);

        Converted other = new Converted();
        other.status = Status.NEW;
        Document past = new Document();
        mapping.write(other, past);
        assertEquals("NEW", past.get("_id"));
        assertEquals(
                "N",
                queries.getMappedObject(
                                new Document("_id", Status.NEW), context.getRequiredPersistentEntity(Converted.class))
                        .get("_id"));
    }

    /** A converter that cannot be made: an abstract class. */
    static final class Broken {
        abstract static class EntityConverter implements AttributeConverter<Broken, String> {}
    }

    @Test
    void anEnumIsStoredByItsCodeAndReadBack() {
        assertEquals("N", AttributeValueConverter.stored(Status.NEW));
        // A constant with a body is a subclass of its enum: the enum's converter still applies.
        assertEquals("P", AttributeValueConverter.stored(Status.PAID));
        assertSame(Status.PAID, AttributeValueConverter.readAs("P", Status.class));
        assertEquals(
                Arrays.asList("N", "P"), AttributeValueConverter.storedAll(Arrays.asList(Status.NEW, Status.PAID)));
        assertEquals(Collections.emptyList(), AttributeValueConverter.storedAll(null));
    }

    @Test
    void aValueTypeIsStoredThroughItsJpaConverter() {
        assertEquals("250", AttributeValueConverter.stored(new Amount(250)));
        assertEquals(250, ((Amount) AttributeValueConverter.readAs("250", Amount.class)).cents);
    }

    @Test
    void whatHasNoConverterIsStoredAsItIs() {
        assertEquals("text", AttributeValueConverter.stored("text"));
        assertEquals(7, AttributeValueConverter.readAs(7, Integer.class));
        assertEquals("x", AttributeValueConverter.readAs("x", Integer.class));
        assertNull(AttributeValueConverter.stored(null));
        assertNull(AttributeValueConverter.readAs(null, Status.class));
        // A value already of the type is not converted again.
        assertSame(Status.NEW, AttributeValueConverter.readAs(Status.NEW, Status.class));
    }

    @Test
    void theConverterReadsThePropertysType() {
        MongoPersistentProperty property = mock(MongoPersistentProperty.class);
        doReturn(Status.class).when(property).getType();
        MongoConversionContext context = mock(MongoConversionContext.class);
        doReturn(property).when(context).getProperty();
        AttributeValueConverter converter = new AttributeValueConverter();
        assertSame(Status.NEW, converter.read("N", context));
        assertEquals("N", converter.write(Status.NEW, context));
        assertNull(converter.read(null, context));
        // Without a property to read the type of, the value is left as it is.
        assertEquals("N", converter.read("N", null));
        MongoConversionContext noProperty = mock(MongoConversionContext.class);
        assertEquals("N", converter.read("N", noProperty));
    }

    @Test
    void moneyIsReadBackFromTheDecimal128MongoDbKeepsItsAmountAs() {
        io.elasticore.springboot3.domain.Money price =
                (io.elasticore.springboot3.domain.Money) AttributeValueConverter.readAs(
                        new java.math.BigDecimal("12.50"), io.elasticore.springboot3.domain.Money.class);
        Object stored = AttributeValueConverter.stored(price);
        assertEquals(
                0, new java.math.BigDecimal("12.50").compareTo((java.math.BigDecimal) stored), String.valueOf(stored));
        // MongoDB keeps a BigDecimal as Decimal128, and that is what a read hands back.
        Object read = AttributeValueConverter.readAs(
                new org.bson.types.Decimal128(new java.math.BigDecimal("12.50")),
                io.elasticore.springboot3.domain.Money.class);
        assertEquals(price, read);
        // A type without a converter gets the decimal, not the BSON type.
        assertEquals(
                new java.math.BigDecimal("3"),
                AttributeValueConverter.readAs(
                        new org.bson.types.Decimal128(new java.math.BigDecimal("3")), String.class));
    }

    @Test
    void aConverterThatCannotBeMadeIsSaid() {
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> AttributeValueConverter.readAs("x", Broken.class));
        assertEquals(true, e.getMessage().contains("Broken$EntityConverter"), e.getMessage());
    }
}
