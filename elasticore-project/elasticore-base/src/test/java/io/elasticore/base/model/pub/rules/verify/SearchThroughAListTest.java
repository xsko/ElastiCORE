package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A search by a field of the rows a list holds asks whether there is one: a row that has two comes once. */
public class SearchThroughAListTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Buyer:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      city: string(20)",
            "      visits: List<Visit> @OneToMany(mappedBy=\"buyer\")",
            "  Visit:",
            "    meta: entity @aggregate(Buyer)",
            "    fields:",
            "      visitId: long @id @sequence",
            "      buyer: Buyer @ManyToOne",
            "      place: string(20)",
            "      count: int",
            "      cameOn: date",
            "  Deal:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      dealId: long @id @sequence",
            "      buyer: Buyer @ManyToOne",
            "dto:",
            "  BuyerSrchDTO:",
            "    meta: dto @searchable(entity=Buyer)",
            "    fields:",
            "      city: string(20) @search(eq)",
            "      place: string(20) @search(eq) @ref(visits.place)",
            "      placeLike: string(20) @search(like) @ref(visits.place)",
            "      placeAny: string(20) @search @ref(visits.place)",
            "      places: List<String> @search(in) @ref(visits.place)",
            "      most: int @search(<=) @ref(visits.count)",
            "      cameOn: date @search(between) @ref(visits.cameOn)",
            "      member: string(20) @search(like) @ref(visits.place)",
            "  DealSrchDTO:",
            "    meta: dto @searchable(entity=Deal)",
            "    fields:",
            "      buyerCity: string(20) @search(eq) @ref(buyer.city)",
            "      visited: string(20) @search(%_) @ref(buyer.visits.place)",
            "");

    private static final String ANY =
            "sp = io.elasticore.springboot3.mapper.Members.<%s, %s>and(sp, \"%s\", (c, member) -> %s);";

    private static void has(String mapper, String type, String path, String condition) {
        String line = String.format(ANY, path.startsWith("buyer.") ? "Deal" : "Buyer", type, path, condition);
        assertTrue(mapper.contains(line), line + "\n" + mapper);
    }

    @ParameterizedTest
    @ValueSource(strings = {"layered", "ddd", "hexagonal"})
    @DisplayName("every condition of a search is asked of the members, a list further on included")
    public void everyCondition(String architecture) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", MODEL)) {
            String mapper = p.file("CrmMapper");
            has(mapper, "String", "visits.place", "c.equal(member,place)");
            has(mapper, "Object", "visits.place", "member.in(places)");
            has(
                    mapper,
                    "String",
                    "visits.place",
                    "c.like(c.lower(member),\"%\" +likeText(trim(placeLike).toLowerCase(java.util.Locale.ROOT))+ \"%\",'!')");
            has(mapper, "String", "visits.place", "c.like(member,placeAny)");
            has(mapper, "String", "visits.place", "c.equal(member,placeAny)");
            has(mapper, "Integer", "visits.count", "c.lessThanOrEqualTo(member,most)");
            has(mapper, "java.time.LocalDate", "visits.cameOn", "c.greaterThanOrEqualTo(member,cameOnFrom)");
            has(mapper, "java.time.LocalDate", "visits.cameOn", "c.lessThan(member,cameOnTo_2)");
            has(mapper, "String", "buyer.visits.place", "c.like(member,\"%\" +likeText(trim(visited)),'!')");
            // A search field called as the lambda's parameter has another local.
            assertFalse(mapper.contains("String member = "), mapper);
            // A reference to one row is read as before.
            assertTrue(mapper.contains("c.equal(r.get(\"buyer\").get(\"city\"),buyerCity)"), mapper);
            assertFalse(mapper.contains("get(\"visits\")"), mapper);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"layered", "ddd", "hexagonal"})
    @DisplayName("Kotlin asks the same")
    public void inKotlin(String architecture) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, "kotlin", "jpa", "", MODEL)) {
            String mapper = p.file("CrmMapper");
            String members = "sp = io.elasticore.springboot3.mapper.Members.and<";
            for (String line : new String[] {
                "Buyer, String>(sp, \"visits.place\") { c, member -> c.equal(member,place!!) }",
                "Buyer, Any>(sp, \"visits.place\") { c, member -> member.`in`(places) }",
                "Buyer, Int>(sp, \"visits.count\") { c, member -> c.lessThanOrEqualTo(member,most!!) }",
                "Deal, String>(sp, \"buyer.visits.place\") { c, member -> c.like(member,"
            }) assertTrue(mapper.contains(members + line), line + "\n" + mapper);
            assertFalse(mapper.contains("get<Any>(\"visits\")"), mapper);
        }
    }
}
