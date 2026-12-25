package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.GenericTypeResolver;
import org.springframework.data.repository.CrudRepository;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * What JPA alone maps (blueprint-inheritance): an entity that extends one with rows of its own, and a relation in a
 * composite key. The application starts only where the project's DDL has the tables Hibernate maps (ddl-auto: validate).
 */
class InheritanceTest extends Behavior {

    @Autowired
    private ApplicationContext context;

    @BeforeEach
    void entitiesExtendEntities() {
        tablesAreInherited();
    }

    @Test
    @DisplayName("a row of an entity that extends another has the fields of both, and is one of the other's rows")
    void aRowOfTheChildIsOneOfTheParents() {
        long id = post(VISITOR, "/shop/ferryBoat", of("name", "F1", "length", 12, "decks", 3)).is(200).id("vesselId");

        Answer ferry = get(VISITOR, "/shop/ferryBoat/" + id).is(200);
        assertThat(ferry.at("name").asText()).isEqualTo("F1");
        assertThat(ferry.at("length").asInt()).isEqualTo(12);
        assertThat(ferry.at("decks").asInt()).isEqualTo(3);

        Answer vessel = get(VISITOR, "/shop/vessel/" + id).is(200);
        assertThat(vessel.at("length").asInt()).isEqualTo(12);
    }

    @Test
    @DisplayName("a key of several fields taken from an @abstract parent serves the row: it is made, read, changed and deleted")
    void aKeyOfSeveralFieldsFromAParent() {
        for (int door : new int[] {1, 2}) {
            post(VISITOR, "/shop/cupboard", of("storey", 7, "door", door, "content", "c" + door)).is(200);
        }
        assertThat(get(VISITOR, "/shop/cupboard/7/2").is(200).at("content").asText()).isEqualTo("c2");
        put(VISITOR, "/shop/cupboard", of("storey", 7, "door", 2, "content", "new")).is(200);
        assertThat(get(VISITOR, "/shop/cupboard/7/2").is(200).at("content").asText()).isEqualTo("new");
        assertThat(get(VISITOR, "/shop/cupboard/7/1").is(200).at("content").asText()).isEqualTo("c1");
        send(VISITOR, "DELETE", "/shop/cupboard/7/1", null).is(200);
        get(VISITOR, "/shop/cupboard/7/1").is(404);
        get(VISITOR, "/shop/cupboard/7/2").is(200);
    }

    @Test
    @DisplayName("a row keyed by a relation and a number is found by the related row's key and the number")
    @SuppressWarnings("unchecked")
    void aRelationInAKey() {
        long id = post(VISITOR, "/shop/vessel", of("name", "V1", "length", 3)).is(200).id("vesselId");
        CrudRepository<Object, Object> riggings = context.getBean("riggingRepository", CrudRepository.class);
        CrudRepository<Object, Object> vessels = context.getBean("vesselRepository", CrudRepository.class);
        Class<?>[] types =
                GenericTypeResolver.resolveTypeArguments(riggings.getClass().getInterfaces()[0], CrudRepository.class);
        for (int slot : new int[] {1, 2}) {
            Object rigging = BeanUtils.instantiateClass(types[0]);
            // The row itself, or where another aggregate is held by its id, the id (rule guide, "References by id").
            if (LAYERED) ReflectionTestUtils.invokeMethod(rigging, "setVessel", vessels.findById(id).orElseThrow());
            else ReflectionTestUtils.invokeMethod(rigging, "setVesselId", id);
            ReflectionTestUtils.invokeMethod(rigging, "setSlot", slot);
            ReflectionTestUtils.invokeMethod(rigging, "setHook", "h" + slot);
            riggings.save(rigging);
        }

        Object key = BeanUtils.instantiateClass(types[1]);
        ReflectionTestUtils.invokeMethod(key, LAYERED ? "setVessel" : "setVesselId", id);
        ReflectionTestUtils.invokeMethod(key, "setSlot", 2);
        Optional<Object> found = riggings.findById(key);
        assertThat(found).isPresent();
        assertThat(ReflectionTestUtils.<Object>invokeMethod(found.get(), "getHook")).isEqualTo("h2");
        assertThat(riggings.count()).isEqualTo(2);
    }
}
