package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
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
 * {@code @searchFlag(<property>, <condition>)} through elcore3: the Boolean the search DTO declares and the
 * condition each persistence asks with it - the JPA toSpec (Java, Kotlin), the TypeScript client's type, the
 * MyBatis WHERE clause (layered and hexagonal), the MongoDB Criteria (Java, Kotlin) - for every condition; the
 * flags that cannot be asked, said and left out; the 2.x-compatible output, which writes none and says so; and
 * {@code @searchFlag(xEmpty, isNull)}, which writes what the deprecated {@code @search(isnull)} writes.
 */
public class SearchFlagGenerationTest {

    /** Every condition, beside a range on the same field; a collection the search DTO itself leaves out. */
    static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Loan:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      loanId: long @id @sequence",
            "      title: string(100)! @search(like)",
            "      returnedDate: date @search(between) @searchFlag(notReturned, isNull) -- returned on",
            "      memo: string(200) @searchFlag(hasMemo, isNotNull)",
            "      overdue: boolean @searchFlag(onlyOverdue, isTrue)",
            "      archived: boolean @searchFlag(current, isFalse)",
            "      items: List<LoanItem> @OneToMany(mappedBy=\"loan\") @dtype(List<LoanItemDTO>)"
                    + " @searchFlag(noItems, isEmpty) @searchFlag(withItems, isNotEmpty)",
            "",
            "  LoanItem:",
            "    meta: entity -- a member, kept with its loan",
            "    fields:",
            "      itemId: long @id @sequence",
            "      loan: Loan @ManyToOne",
            "      sku: string(20)",
            "",
            "dto:",
            "  LoanItemDTO:",
            "    meta: dto @template(LoanItem)",
            "  LoanQuery:",
            "    meta: dto @searchable(entity=Loan, pageable=true)",
            "    fields:",
            "      title: string(100) @search(like)",
            "");

    /** Flags that cannot be asked of their fields: each said, none written. */
    static final String MISUSED = String.join(
            "\n",
            "entity:",
            "  Book:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      bookId: long @id @sequence @searchFlag(noKey, isNull)",
            "      title: string(100)! @searchFlag(noTitle, isNull)",
            "      price: int @searchFlag(free, isTrue)",
            "      code: string(10) @searchFlag(noCode, isEmpty)",
            "      note: string(100) @searchFlag(title, isNull)",
            "      tag: string(10) @searchFlag(untagged, isBlank)",
            "      label: string(10) @searchFlag(onlyLabel)",
            "      shelf: string(10) @searchFlag(2shelf, isNull)",
            "      kept: string(10) @searchFlag(unkept, ISNULL)",
            "      shelfNo: string(10) @searchFlag(Shelved, isNull)",
            "      kind: string(10) @searchFlag(class, isNull)",
            "      genre: string(10) @searchFlag(is, isNull)",
            "      place: string(10) @searchFlag(sp, isNull)",
            "      volume: string(10) @searchFlag(and, isNull)",
            "      tags: List<String> @searchFlag(untagged, isNull) @searchFlag(noTags, isEmpty)",
            "",
            "  Shelf:",
            "    meta: entity -- a shelf, which no search DTO searches",
            "    fields:",
            "      shelfId: long @id @sequence",
            "      label: string(10) @searchFlag(unlabelled, isNull)",
            "");

    private static final List<File> projects = new ArrayList<File>();

    @AfterAll
    static void cleanUp() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        for (File project : projects) delete(project);
    }

    // ---- JPA ----------------------------------------------------------------------------------

    @Test
    public void theSearchDtoDeclaresOneBooleanPerFlag() throws Exception {
        File p = generate(MODEL, "jpa", "layered", "java", false, false);
        String dto = found(p, "LoanSrchDTO.java").replace("\n\t", "\n");
        assertTrue(
                dto.contains("/*\n  returned on\n*/\n"
                        + "@Schema(description = \"returned on Field is empty (true) or set (false). field:returnedDate\"  )\n"
                        + "private Boolean notReturned;"),
                dto);
        // The range of the same field is still there, before it.
        assertTrue(dto.indexOf("returnedDateTo;") < dto.indexOf("notReturned;"), dto);
        assertTrue(
                dto.contains("@Schema(description = \"Field is set (true) or empty (false). field:memo\"  )\n"
                        + "private Boolean hasMemo;"),
                dto);
        assertTrue(
                dto.contains("@Schema(description = \"Field is true (true) or false (false). field:overdue\"  )\n"
                        + "private Boolean onlyOverdue;"),
                dto);
        assertTrue(
                dto.contains("@Schema(description = \"Field is false (true) or true (false). field:archived\"  )\n"
                        + "private Boolean current;"),
                dto);
        assertTrue(
                dto.contains("@Schema(description = \"Field has no items (true) or has some (false). field:items\"  )\n"
                        + "private Boolean noItems;"),
                dto);
        assertTrue(dto.contains("private Boolean withItems;"), dto);
        // The collection is not written, so its flags come after the fields that are, before the paging.
        assertTrue(dto.indexOf("private Boolean current;") < dto.indexOf("private Boolean noItems;"), dto);
        assertTrue(dto.indexOf("private Boolean withItems;") < dto.indexOf("private String sortCode;"), dto);
        // A flag searches by itself: the collection is no property of the search.
        assertFalse(dto.contains("List<"), dto);

        // The search DTO the model declares asks the same flags.
        String query = found(p, "LoanQuery.java");
        for (String prop : new String[] {"notReturned", "hasMemo", "onlyOverdue", "current", "noItems", "withItems"}) {
            assertTrue(query.contains("private Boolean " + prop + ";"), prop + "\n" + query);
        }
    }

    @Test
    public void toSpecAsksEachConditionAndItsPair() throws Exception {
        File p = generate(MODEL, "jpa", "layered", "java", false, false);
        String mapper = found(p, "LibraryMapper.java");
        assertTrue(
                mapper.contains("        Boolean notReturned = searchDTO.getNotReturned();\n"
                        + "        if(hasValue(notReturned)){\n"
                        + "            if(notReturned){\n"
                        + "                sp = sp.and((r,q,c) -> c.isNull(r.get(\"returnedDate\")));\n"
                        + "            }else{\n"
                        + "                sp = sp.and((r,q,c) -> c.isNotNull(r.get(\"returnedDate\")));\n"
                        + "            }\n"
                        + "        }\n"),
                mapper);
        assertTrue(
                mapper.contains("c.isNotNull(r.get(\"memo\")));\n            }else{\n"
                        + "                sp = sp.and((r,q,c) -> c.isNull(r.get(\"memo\")));"),
                mapper);
        assertTrue(
                mapper.contains("c.isTrue(r.get(\"overdue\")));\n            }else{\n"
                        + "                sp = sp.and((r,q,c) -> c.isFalse(r.get(\"overdue\")));"),
                mapper);
        assertTrue(
                mapper.contains("c.isFalse(r.get(\"archived\")));\n            }else{\n"
                        + "                sp = sp.and((r,q,c) -> c.isTrue(r.get(\"archived\")));"),
                mapper);
        assertTrue(
                mapper.contains("c.isEmpty(r.get(\"items\")));\n            }else{\n"
                        + "                sp = sp.and((r,q,c) -> c.isNotEmpty(r.get(\"items\")));"),
                mapper);
        assertTrue(mapper.contains("Boolean withItems = searchDTO.getWithItems();"), mapper);
        // The range beside the flag is read as before.
        assertTrue(mapper.contains("searchDTO.getReturnedDateFrom()"), mapper);
        // Both search DTOs are read.
        assertTrue(mapper.contains("Boolean noItems = searchDTO.getNoItems();"), mapper);
        assertTrue(mapper.contains("toSpec(LoanQuery searchDTO"), mapper);
    }

    @Test
    public void kotlinDeclaresAndReadsTheFlags() throws Exception {
        File p = generate(MODEL, "jpa", "layered", "kotlin", false, false);
        String dto = found(p, "LoanSrchDTO.kt");
        assertTrue(dto.contains("var notReturned: Boolean? = null"), dto);
        assertTrue(dto.contains("var noItems: Boolean? = null"), dto);
        String mapper = found(p, "LibraryMapper.kt");
        assertTrue(
                mapper.contains("        val onlyOverdue = searchDTO.onlyOverdue\n"
                        + "        if(hasValue(onlyOverdue)){\n"
                        + "            if(onlyOverdue!!){\n"
                        + "                sp = sp.and(Specification<Loan> { r,q,c -> c.isTrue(r.get<Boolean>(\"overdue\")) })\n"
                        + "            }else{\n"
                        + "                sp = sp.and(Specification<Loan> { r,q,c -> c.isFalse(r.get<Boolean>(\"overdue\")) })\n"
                        + "            }\n"
                        + "        }\n"),
                mapper);
        assertTrue(mapper.contains("c.isEmpty(r.get<Collection<*>>(\"items\"))"), mapper);
        assertTrue(mapper.contains("c.isNull(r.get<java.time.LocalDate>(\"returnedDate\"))"), mapper);
    }

    @Test
    public void theTypeScriptClientSendsTheFlags() throws Exception {
        File p = generate(MODEL, "jpa", "layered", "java", true, false);
        String ts = found(p, "LoanSrchDTO.ts");
        for (String prop : new String[] {"notReturned", "hasMemo", "onlyOverdue", "current", "noItems", "withItems"}) {
            assertTrue(ts.contains(prop + "?: boolean;"), prop + "\n" + ts);
        }
    }

    // ---- MyBatis and MongoDB ----------------------------------------------------------------

    @Test
    public void myBatisWritesEachConditionInTheWhereClause() throws Exception {
        for (String architecture : new String[] {"layered", "hexagonal"}) {
            File p = generate(MODEL, "mybatis", architecture, "java", false, false);
            String xml = foundResource(p, "LoanRepository.xml");
            assertTrue(
                    xml.contains("<if test=\"s.notReturned != null\"><choose><when test=\"s.notReturned\">"
                            + "AND t.returned_date IS NULL</when><otherwise>AND t.returned_date IS NOT NULL</otherwise>"
                            + "</choose></if>"),
                    architecture + "\n" + xml);
            assertTrue(
                    xml.contains("<when test=\"s.hasMemo\">AND t.memo IS NOT NULL</when><otherwise>AND t.memo IS"
                            + " NULL</otherwise>"),
                    xml);
            assertTrue(
                    xml.contains("<if test=\"s.onlyOverdue != null\">AND t.overdue = #{s.onlyOverdue,"
                            + "jdbcType=BOOLEAN}</if>"),
                    xml);
            assertTrue(xml.contains("<bind name=\"b"), xml);
            assertTrue(xml.contains("value=\"!s.current\"/>AND t.archived = #{b"), xml);
            assertTrue(
                    xml.contains(
                            "<if test=\"s.noItems != null\"><choose><when test=\"s.noItems\">AND NOT EXISTS"
                                    + " (SELECT 1 FROM loan_item sf WHERE sf.loan_loan_id = t.loan_id)</when><otherwise>AND EXISTS"
                                    + " (SELECT 1 FROM loan_item sf WHERE sf.loan_loan_id = t.loan_id)</otherwise></choose></if>"),
                    xml);
            assertTrue(xml.contains("<when test=\"s.withItems\">AND EXISTS"), xml);
            // hasCondition counts every flag, so an update by condition may name one alone.
            String repo = found(p, "LoanRepository.java");
            assertTrue(repo.contains("search.getNoItems() != null"), repo);
            assertTrue(repo.contains("search.getCurrent() != null"), repo);
        }
    }

    @Test
    public void myBatisCountsNoDeletedMember() throws Exception {
        String model =
                MODEL.replace("      sku: string(20)\n", "      sku: string(20)\n      removedAt: datetime @deleted\n");
        File p = generate(model, "mybatis", "layered", "java", false, false);
        String xml = foundResource(p, "LoanRepository.xml");
        assertTrue(
                xml.contains("<when test=\"s.noItems\">AND NOT EXISTS (SELECT 1 FROM loan_item sf WHERE"
                        + " sf.loan_loan_id = t.loan_id AND sf.removed_at IS NULL)</when>"),
                xml);
    }

    @Test
    public void mongoAsksTheDocument() throws Exception {
        File p = generate(MODEL, "mongo", "layered", "java", false, false);
        String repo = found(p, "LoanRepository.java");
        assertTrue(
                repo.contains("if (s.getNotReturned() != null) and.add(Boolean.TRUE.equals(s.getNotReturned())"
                        + " ? Criteria.where(\"returnedDate\").is(null) : Criteria.where(\"returnedDate\").ne(null));"),
                repo);
        assertTrue(
                repo.contains("? Criteria.where(\"overdue\").is(true) : Criteria.where(\"overdue\").is(false)"), repo);
        assertTrue(
                repo.contains("? Criteria.where(\"archived\").is(false) : Criteria.where(\"archived\").is(true)"),
                repo);
        assertTrue(
                repo.contains("? new Criteria().orOperator(Criteria.where(\"items\").is(null),"
                        + " Criteria.where(\"items\").size(0)) : Criteria.where(\"items\").ne(null).not().size(0)"),
                repo);
        assertTrue(repo.contains("s.getWithItems() != null"), repo);

        File kt = generate(MODEL, "mongo", "layered", "kotlin", false, false);
        String ktRepo = found(kt, "LoanRepository.kt");
        assertTrue(
                ktRepo.contains(
                        "if (s.notReturned != null) and.add(if (s.notReturned == true)"
                                + " Criteria.where(\"returnedDate\").`is`(null) else Criteria.where(\"returnedDate\").ne(null))"),
                ktRepo);
        assertTrue(
                ktRepo.contains("Criteria().orOperator(Criteria.where(\"items\").`is`(null),"
                        + " Criteria.where(\"items\").size(0))"),
                ktRepo);
        assertTrue(ktRepo.contains("s.hasMemo != null"), ktRepo);
    }

    /**
     * MyBatis in Kotlin (main): the same mapper XML, and the Kotlin mapper's hasCondition counts every flag - in every
     * architecture, as the Java mapper does.
     */
    @Test
    public void myBatisKotlinWritesTheFlagsInEveryArchitecture() throws Exception {
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            File p = generate(MODEL, "mybatis", architecture, "kotlin", false, false);
            String xml = foundResource(p, "LoanRepository.xml");
            assertTrue(
                    xml.contains("<if test=\"s.notReturned != null\"><choose><when test=\"s.notReturned\">"
                            + "AND t.returned_date IS NULL</when><otherwise>AND t.returned_date IS NOT NULL</otherwise>"
                            + "</choose></if>"),
                    architecture + "\n" + xml);
            assertTrue(xml.contains("value=\"!s.current\"/>AND t.archived = #{b"), architecture + "\n" + xml);
            assertTrue(
                    xml.contains("<when test=\"s.noItems\">AND NOT EXISTS (SELECT 1 FROM loan_item sf WHERE"
                            + " sf.loan_loan_id = t.loan_id)</when>"),
                    architecture + "\n" + xml);
            String repo = found(p, "LoanRepository.kt");
            assertTrue(repo.contains("search.noItems != null"), architecture + "\n" + repo);
            assertTrue(repo.contains("search.onlyOverdue != null"), architecture + "\n" + repo);
        }
        // And the Java mapper under ddd, beside the layered and hexagonal ones above.
        File p = generate(MODEL, "mybatis", "ddd", "java", false, false);
        assertTrue(foundResource(p, "LoanRepository.xml").contains("<when test=\"s.hasMemo\">AND t.memo IS NOT NULL"));
        assertTrue(found(p, "LoanRepository.java").contains("search.getHasMemo() != null"));
    }

    /** MongoDB under ddd and hexagonal (main): the repository the ports call asks the same Criteria. */
    @Test
    public void mongoAsksTheDocumentInEveryArchitecture() throws Exception {
        for (String architecture : new String[] {"ddd", "hexagonal"}) {
            File p = generate(MODEL, "mongo", architecture, "java", false, false);
            String repo = found(p, "LoanRepository.java");
            assertTrue(
                    repo.contains(
                            "if (s.getNotReturned() != null) and.add(Boolean.TRUE.equals(s.getNotReturned())"
                                    + " ? Criteria.where(\"returnedDate\").is(null) : Criteria.where(\"returnedDate\").ne(null));"),
                    architecture + "\n" + repo);
            assertTrue(repo.contains("s.getWithItems() != null"), architecture + "\n" + repo);

            File kt = generate(MODEL, "mongo", architecture, "kotlin", false, false);
            String ktRepo = found(kt, "LoanRepository.kt");
            assertTrue(
                    ktRepo.contains("if (s.onlyOverdue != null) and.add(if (s.onlyOverdue == true)"
                            + " Criteria.where(\"overdue\").`is`(true) else Criteria.where(\"overdue\").`is`(false))"),
                    architecture + "\n" + ktRepo);
            assertTrue(ktRepo.contains("s.hasMemo != null"), architecture + "\n" + ktRepo);
        }
    }

    // ---- what cannot be asked ------------------------------------------------------------------

    @Test
    public void aFlagThatCannotBeAskedIsSaidAndLeftOut() throws Exception {
        String[] log = new String[1];
        File p = generate(MISUSED, "jpa", "layered", "java", false, false, log);
        String out = log[0];
        assertTrue(out.contains("Book.bookId: @searchFlag(noKey, isNull) is left out - bookId is the key"), out);
        assertTrue(out.contains("Book.title: @searchFlag(noTitle, isNull) is left out - title is required (!)"), out);
        assertTrue(out.contains("Book.price: @searchFlag(free, isTrue) is left out - price is not a boolean"), out);
        assertTrue(out.contains("Book.code: @searchFlag(noCode, isEmpty) is left out - code is not a collection"), out);
        assertTrue(
                out.contains("Book.note: @searchFlag(title, isNull) is left out - title is already a property of"
                        + " BookSrchDTO"),
                out);
        assertTrue(
                out.contains("Book.tag: @searchFlag(untagged, isBlank) is left out - isBlank is not a condition"), out);
        assertTrue(
                out.contains("Book.label: @searchFlag(onlyLabel) is left out - it takes a property name and a"
                        + " condition"),
                out);
        assertTrue(
                out.contains(
                        "Book.shelf: @searchFlag(2shelf, isNull) is left out - 2shelf is not a property" + " name"),
                out);
        // Names Java, Kotlin, the MyBatis XML or the generated toSpec could not take.
        assertTrue(
                out.contains("Book.shelfNo: @searchFlag(Shelved, isNull) is left out - Shelved starts with a capital"),
                out);
        for (String[] said : new String[][] {{"kind", "class"}, {"genre", "is"}, {"place", "sp"}, {"volume", "and"}}) {
            assertTrue(
                    out.contains(String.format(
                            "Book.%s: @searchFlag(%s, isNull) is left out - %s is a word Java, Kotlin, MyBatis or the"
                                    + " generated search code keeps for itself",
                            said[0], said[1], said[1])),
                    said[1] + "\n" + out);
        }
        // A list of values is never null, and is no collection of entities either: neither is advised.
        assertTrue(
                out.contains("Book.tags: @searchFlag(untagged, isNull) is left out - tags is a list of values, which"
                        + " is never null - a flag does not ask it."),
                out);
        assertTrue(
                out.contains("Book.tags: @searchFlag(noTags, isEmpty) is left out - tags is not a collection of"
                        + " entities"),
                out);
        // An entity no search DTO searches.
        assertTrue(
                out.contains("Shelf.label: @searchFlag(unlabelled, isNull) is left out - Shelf has no search DTO (no"
                        + " @expose, no @searchable(entity=Shelf) DTO), so no request could send it."),
                out);
        String dto = found(p, "BookSrchDTO.java");
        for (String prop : new String[] {
            "noKey",
            "noTitle",
            "free",
            "noCode",
            "untagged",
            "onlyLabel",
            "2shelf",
            "Shelved",
            "class",
            "is",
            "sp",
            "and",
            "noTags"
        }) {
            assertFalse(dto.contains(" " + prop + ";"), prop + "\n" + dto);
        }
        // The one title property is the field's own.
        assertEquals(1, count(dto, "private String title;"), dto);
        // A condition is read whatever its case.
        assertTrue(dto.contains("private Boolean unkept;"), dto);
        String mapper = found(p, "LibraryMapper.java");
        assertTrue(mapper.contains("c.isNull(r.get(\"kept\"))"), mapper);
        assertFalse(mapper.contains("noKey"), mapper);
    }

    @Test
    public void aFlagOfAnAbstractParentIsThatOfTheEntitiesThatExtendIt() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Buyer:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      buyerId: long @id @sequence",
                "  Handed:",
                "    meta: entity @abstract",
                "    fields:",
                "      memo: string(20) @searchFlag(noMemo, isNull)",
                "      buyer: Buyer @ManyToOne @searchFlag(noBuyer, isNull)",
                "  Sale:",
                "    meta: entity @expose(20) @extend(Handed)",
                "    fields:",
                "      saleId: long @id @sequence",
                "  Slip:",
                "    meta: entity @extend(Handed)",
                "    fields:",
                "      slipId: long @id @sequence",
                "");
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", model)) {
                String dto = p.file("SaleSrchDTO");
                assertTrue(dto.contains("private Boolean noMemo;") && dto.contains("private Boolean noBuyer;"), dto);
                assertFalse(p.log.contains("Handed.memo") || p.log.contains("Handed.buyer"), p.log);
                // Nobody searches a slip: it is said of the slip, for each flag it takes over.
                for (String flag : new String[] {"memo: @searchFlag(noMemo", "buyer: @searchFlag(noBuyer"}) {
                    assertTrue(
                            p.log.contains("Slip." + flag + ", isNull) is left out - Slip has no search DTO"), p.log);
                }
            }
        }
    }

    /** A relation and its inverse: the passport's row holds the key, the person's does not. */
    static final String RELATIONS = String.join(
            "\n",
            "entity:",
            "  Person:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      personId: long @id @sequence",
            "      name: string(20)",
            "      passport: Passport @OneToOne(mappedBy=\"holder\") @searchFlag(noPassport, isNull)",
            "  Passport:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      passportId: long @id @sequence",
            "      holder: Person @OneToOne @searchFlag(unheld, isNull)",
            "      issuer: Person @ManyToOne @searchFlag(hasIssuer, isNotNull)",
            "");

    @Test
    public void aRelationWhoseKeyTheOtherTableHoldsIsSaidAndLeftOutInEveryMode() throws Exception {
        String said = "Person.passport: @searchFlag(noPassport, isNull) is left out - passport is a relation whose key"
                + " the other table holds (mappedBy=\"holder\"), so this row has no column to ask - put the flag on"
                + " Passport.holder instead.";
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            String[] log = new String[1];
            // MongoDB refuses the searches @expose derives here by itself (a relation's id is not stored in the
            // document), so there Person is searched through a declared search DTO of its name only.
            boolean mongo = "mongo".equals(mode);
            String model = mongo
                    ? RELATIONS.replace("    meta: entity @expose(20) @access(*=public)", "    meta: entity")
                            + "dto:\n  PersonQuery:\n    meta: dto @searchable(entity=Person)\n    fields:\n"
                            + "      name: string(20) @search(like)\n"
                    : RELATIONS;
            File p = generate(model, mode, "layered", "java", false, false, log);
            assertTrue(log[0].contains(said), mode + "\n" + log[0]);
            assertFalse(
                    found(p, mongo ? "PersonQuery.java" : "PersonSrchDTO.java").contains("noPassport"), mode);
            if (!mongo) assertFalse(found(p, "PersonRepository.java").contains("NoPassport"), mode);
        }
    }

    @Test
    public void aRelationWhoseKeyTheRowHoldsIsAskedByItsKey() throws Exception {
        String[] log = new String[1];
        File p = generate(RELATIONS, "jpa", "layered", "java", false, false, log);
        assertFalse(log[0].contains("Passport.holder: @searchFlag"), log[0]);
        assertFalse(log[0].contains("Passport.issuer: @searchFlag"), log[0]);
        String dto = found(p, "PassportSrchDTO.java");
        assertTrue(dto.contains("private Boolean unheld;"), dto);
        assertTrue(dto.contains("private Boolean hasIssuer;"), dto);
        String mapper = found(p, "LibraryMapper.java");
        assertTrue(mapper.contains("sp = sp.and((r,q,c) -> c.isNull(r.get(\"holder\")));"), mapper);
        assertTrue(mapper.contains("sp = sp.and((r,q,c) -> c.isNotNull(r.get(\"issuer\")));"), mapper);
        assertFalse(mapper.contains("noPassport"), mapper);

        File kt = generate(RELATIONS, "jpa", "layered", "kotlin", false, false);
        String ktMapper = found(kt, "LibraryMapper.kt");
        assertTrue(ktMapper.contains("c.isNull(r.get<Person>(\"holder\"))"), ktMapper);

        File mb = generate(RELATIONS, "mybatis", "layered", "java", false, false);
        String xml = foundResource(mb, "PassportRepository.xml");
        assertTrue(xml.contains("<when test=\"s.unheld\">AND t.holder_person_id IS NULL</when>"), xml);
        assertTrue(xml.contains("<when test=\"s.hasIssuer\">AND t.issuer_person_id IS NOT NULL</when>"), xml);
    }

    /** An embedded value, and a collection of another collection's documents: JPA asks both. */
    static final String QUERY_REFUSED = String.join(
            "\n",
            "entity:",
            "  Shelf:",
            "    meta: entity @root @expose(20) @access(*=public)",
            "    fields:",
            "      shelfId: long @id @sequence",
            "      label: string(20)",
            "      kind: ShelfKind @searchFlag(noKind, isNull)",
            "      address: Address @Embedded @searchFlag(noAddress, isNull)",
            "      books: List<Book> @OneToMany(mappedBy=\"shelf\") @searchFlag(noBooks, isEmpty)",
            "  Book:",
            "    meta: entity @root @expose(20) @access(*=public)",
            "    fields:",
            "      bookId: long @id @sequence",
            "      title: string(40)",
            "      shelf: Shelf @ManyToOne",
            "  Address:",
            "    meta: entity @embeddable",
            "    fields:",
            "      street: string(100)",
            "      city: string(50)",
            "enumeration:",
            "  ShelfKind:",
            "    meta: enum",
            "    fields:",
            "      code: string(2) @code",
            "    enum:",
            "      WALL: WA",
            "      FREE: FR",
            "");

    /**
     * A flag the mode's query cannot ask is left out everywhere - the search DTO, the TypeScript client, the query
     * and its hasCondition - not only from the query: declared, a request that sends it beside another condition
     * would search, update or delete by that other condition alone. MyBatis has no one column for an embedded value;
     * MongoDB stores neither the embedded value as a value nor the books in the shelf's document.
     */
    @Test
    public void aFlagTheQueryCannotAskIsLeftOutOfTheSearchDtoToo() throws Exception {
        File jpa = generate(QUERY_REFUSED, "jpa", "layered", "java", false, false);
        String jpaDto = found(jpa, "ShelfSrchDTO.java");
        assertTrue(jpaDto.contains("private Boolean noAddress;"), jpaDto);
        assertTrue(jpaDto.contains("private Boolean noBooks;"), jpaDto);

        String[] log = new String[1];
        File mb = generate(QUERY_REFUSED, "mybatis", "layered", "java", false, false, log);
        assertTrue(
                log[0].contains("Shelf.address: @searchFlag(noAddress, isNull) is left out under mode: mybatis"),
                log[0]);
        String mbDto = found(mb, "ShelfSrchDTO.java");
        assertFalse(mbDto.contains("noAddress"), mbDto);
        assertTrue(mbDto.contains("private Boolean noBooks;"), mbDto);
        assertTrue(mbDto.contains("private Boolean noKind;"), mbDto);
        assertFalse(found(mb, "ShelfRepository.java").contains("NoAddress"));
        assertFalse(foundResource(mb, "ShelfRepository.xml").contains("noAddress"));

        File mbKt = generate(QUERY_REFUSED, "mybatis", "hexagonal", "kotlin", false, false);
        String mbKtDto = found(mbKt, "ShelfSrchDTO.kt");
        assertFalse(mbKtDto.contains("noAddress"), mbKtDto);
        assertTrue(mbKtDto.contains("noBooks"), mbKtDto);
        assertTrue(mbKtDto.contains("noKind"), mbKtDto);

        File mbTs = generate(QUERY_REFUSED, "mybatis", "layered", "java", true, false);
        String ts = found(mbTs, "ShelfSrchDTO.ts");
        assertFalse(ts.contains("noAddress"), ts);
        assertTrue(ts.contains("noBooks?: boolean;"), ts);
        assertTrue(ts.contains("noKind?: boolean;"), ts);

        String[] mongoLog = new String[1];
        File mongo = generate(QUERY_REFUSED, "mongo", "layered", "java", false, false, mongoLog);
        for (String said : new String[] {
            "Shelf.address: @searchFlag(noAddress, isNull) is left out under mode: mongo",
            "Shelf.books: @searchFlag(noBooks, isEmpty) is left out under mode: mongo"
        }) {
            assertTrue(mongoLog[0].contains(said), said + "\n" + mongoLog[0]);
        }
        String mongoDto = found(mongo, "ShelfSrchDTO.java");
        assertFalse(mongoDto.contains("noAddress"), mongoDto);
        assertFalse(mongoDto.contains("noBooks"), mongoDto);
        assertTrue(mongoDto.contains("private Boolean noKind;"), mongoDto);
        assertFalse(found(mongo, "ShelfRepository.java").contains("NoBooks"));

        File mongoKt = generate(QUERY_REFUSED, "mongo", "ddd", "kotlin", false, false);
        String mongoKtDto = found(mongoKt, "ShelfSrchDTO.kt");
        assertFalse(mongoKtDto.contains("noAddress"), mongoKtDto);
        assertFalse(mongoKtDto.contains("noBooks"), mongoKtDto);
        assertTrue(mongoKtDto.contains("noKind"), mongoKtDto);
    }

    // ---- 2.x and @search(isnull) ----------------------------------------------------------------

    @Test
    public void theCompatibleOutputWritesNoFlagAndSaysSo() throws Exception {
        String[] log = new String[1];
        File p = generate(MODEL, "jpa", "layered", "java", false, true, log);
        assertTrue(
                log[0].contains("Loan.returnedDate: @searchFlag is written by the 3.0 code only - the"
                        + " 2.x-compatible output (output = 'v2') leaves it out"),
                log[0]);
        String dto = found(p, "LoanSrchDTO.java");
        assertFalse(dto.contains("notReturned"), dto);
        assertFalse(dto.contains("noItems"), dto);
        String mapper = found(p, "LibraryMapper.java");
        assertFalse(mapper.contains("notReturned"), mapper);
        assertFalse(mapper.contains("c.isEmpty("), mapper);
    }

    /**
     * The replacement the deprecation names: the same returnedDateEmpty property, asked with the same condition and
     * query in every mode. Under @expose the field then keeps the search its type gives it as well - a date its
     * From/To range - so the search DTO gains those two properties, and the notice says so.
     */
    @Test
    public void searchFlagXEmptyAsksWhatSearchIsnullAsksAndTheFieldKeepsItsOwnSearch() throws Exception {
        String isnull = MODEL.replace("@search(between) @searchFlag(notReturned, isNull)", "@search(isnull)");
        String flag = MODEL.replace(
                "@search(between) @searchFlag(notReturned, isNull)", "@searchFlag(returnedDateEmpty, isNull)");
        String[] log = new String[1];
        File oldJpa = generate(isnull, "jpa", "layered", "java", false, false, log);
        String notice = "Loan.returnedDate: @search(isnull) is deprecated - write @searchFlag(returnedDateEmpty,"
                + " isNull): the same returnedDateEmpty property, searched the same way, placed after"
                + " returnedDateFrom and returnedDateTo - under @expose the field then searches by its type as well,"
                + " so the search DTO gains returnedDateFrom and returnedDateTo.";
        assertTrue(log[0].contains(notice), log[0]);
        // A notice under the deprecated DSL, which -Pstrict does not count - not a DSL warning.
        int header = log[0].indexOf("[elcore3] Deprecated DSL - still generated");
        assertTrue(header >= 0 && log[0].indexOf(notice) > header, log[0]);
        assertFalse(log[0].contains("DSL validation warnings"), log[0]);
        File newJpa = generate(flag, "jpa", "layered", "java", false, false, log);
        // Following the advice: no notice, and no warning either.
        assertFalse(log[0].contains("is deprecated"), log[0]);
        assertFalse(log[0].contains("DSL validation warnings"), log[0]);

        // The whole DTO: the same properties in the same order, and the range the notice names before the flag.
        List<String> before = properties(found(oldJpa, "LoanSrchDTO.java"));
        List<String> after = properties(found(newJpa, "LoanSrchDTO.java"));
        List<String> expected = new ArrayList<String>(before);
        expected.addAll(
                expected.indexOf("returnedDateEmpty"), java.util.Arrays.asList("returnedDateFrom", "returnedDateTo"));
        assertEquals(expected, after);
        assertEquals(
                around(found(oldJpa, "LoanSrchDTO.java"), "returnedDateEmpty", 1, 0),
                around(found(newJpa, "LoanSrchDTO.java"), "returnedDateEmpty", 1, 0));
        assertEquals(
                around(found(oldJpa, "LibraryMapper.java"), "Boolean returnedDateEmpty", 0, 8),
                around(found(newJpa, "LibraryMapper.java"), "Boolean returnedDateEmpty", 0, 8));

        File oldXml = generate(isnull, "mybatis", "layered", "java", false, false);
        File newXml = generate(flag, "mybatis", "layered", "java", false, false);
        assertEquals(
                around(foundResource(oldXml, "LoanRepository.xml"), "s.returnedDateEmpty", 0, 0),
                around(foundResource(newXml, "LoanRepository.xml"), "s.returnedDateEmpty", 0, 0));

        File oldMongo = generate(isnull, "mongo", "layered", "java", false, false);
        File newMongo = generate(flag, "mongo", "layered", "java", false, false);
        assertEquals(
                around(
                        found(oldMongo, "LoanRepository.java"),
                        "and.add(Boolean.TRUE.equals(s.getReturnedDateEmpty",
                        0,
                        0),
                around(
                        found(newMongo, "LoanRepository.java"),
                        "and.add(Boolean.TRUE.equals(s.getReturnedDateEmpty",
                        0,
                        0));
    }

    /**
     * Where @searchFlag would refuse the field, the notice advises no flag - following it would end in a DSL warning
     * - but says why; a field a declared search DTO carries in keeps no search of its own, so nothing is gained.
     */
    @Test
    public void theNoticeAdvisesAFlagOnlyWhereTheFlagIsTaken() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Book:",
                "    meta: entity @expose(20) @access(*=public)",
                "    fields:",
                "      bookId: long @id @sequence",
                "      title: string(100)! @search(isnull)",
                "      memo: string(100)",
                "      closedAt: datetime",
                "dto:",
                "  BookQuery:",
                "    meta: dto @searchable(entity=Book)",
                "    fields:",
                "      closedAt: datetime @search(isnull)",
                "");
        String[] log = new String[1];
        generate(model, "jpa", "layered", "java", false, false, log);
        assertTrue(
                log[0].contains("Book.title: @search(isnull) is deprecated, and @searchFlag(titleEmpty, isNull) cannot"
                        + " take its place - title is required (!), so it is never empty."),
                log[0]);
        assertFalse(log[0].contains("write @searchFlag(titleEmpty"), log[0]);
        assertTrue(
                log[0].contains("Book.closedAt: @search(isnull) is deprecated - write @searchFlag(closedAtEmpty,"
                        + " isNull): the same closedAtEmpty property, searched the same way, placed after closedAt -"
                        + " the DTO declares the field, so it keeps closedAt as well."),
                log[0]);
    }

    /** MongoDB asks a reference's flattened id - @ref(product.productCode) - as @search(isnull) does: the reference. */
    @Test
    public void mongoAsksAReferenceByItsFlattenedId() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Product:",
                "    meta: entity @expose(20) @access(*=public)",
                "    fields:",
                "      productCode: string(12) @id @genid",
                "      name: string(40)",
                "  Shipment:",
                "    meta: entity @expose(20) @access(*=public)",
                "    fields:",
                "      shipmentId: long @id @sequence",
                "      product: Product @ManyToOne",
                "dto:",
                "  ShipmentSrchDTO:",
                "    meta: dto @searchable(entity=Shipment)",
                "    fields:",
                "      productCode: string(12) @ref(product.productCode) @searchFlag(noProduct, isNull)",
                "      productCodeSet: string(12) @ref(product.productCode) @search(isnull)",
                "");
        String[] log = new String[1];
        File p = generate(model, "mongo", "layered", "java", false, false, log);
        assertFalse(log[0].contains("@searchFlag(noProduct"), log[0]);
        String repo = found(p, "ShipmentRepository.java");
        assertTrue(
                repo.contains("if (s.getNoProduct() != null) and.add(Boolean.TRUE.equals(s.getNoProduct())"
                        + " ? Criteria.where(\"product\").is(null) : Criteria.where(\"product\").ne(null));"),
                repo);
        // The deprecated condition on the same path asks the same.
        assertTrue(
                repo.contains("Criteria.where(\"product\").is(null) : Criteria.where(\"product\").ne(null)" + ");\n"),
                repo);
        assertTrue(repo.contains("s.getProductCodeSetEmpty()"), repo);

        File kt = generate(model, "mongo", "layered", "kotlin", false, false);
        assertTrue(
                found(kt, "ShipmentRepository.kt")
                        .contains("if (s.noProduct != null) and.add(if (s.noProduct == true)"
                                + " Criteria.where(\"product\").`is`(null) else Criteria.where(\"product\").ne(null))"),
                found(kt, "ShipmentRepository.kt"));
    }

    /**
     * MongoDB under ddd (main): one member the document holds - an aggregate's VIP profile - is asked where it is
     * stored, and so is its key flattened into the search DTO (@ref(vipProfile.profileId)); Java and Kotlin.
     */
    @Test
    public void mongoAsksAHeldMemberAndItsKey() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Customer:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields:",
                "      customerId: long @id @sequence",
                "      name: string(40)",
                "      vipProfile: VipProfile @OneToOne @cascade(ALL) @searchFlag(noVip, isNull)",
                "  VipProfile:",
                "    meta: entity @aggregate(Customer)",
                "    fields:",
                "      profileId: long @id @sequence",
                "      tier: string(10)",
                "      customer: Customer @OneToOne(mappedBy=\"vipProfile\")",
                "dto:",
                "  CustomerSrchDTO:",
                "    meta: dto @searchable(entity=Customer)",
                "    fields:",
                "      name: string(40) @search(like)",
                "      vipProfileId: long @ref(vipProfile.profileId) @searchFlag(noVipKey, isNull)",
                "");
        String[] log = new String[1];
        File p = generate(model, "mongo", "ddd", "java", false, false, log);
        assertFalse(log[0].contains("@searchFlag(noVip"), log[0]);
        String repo = found(p, "CustomerRepository.java");
        assertTrue(
                repo.contains("if (s.getNoVip() != null) and.add(Boolean.TRUE.equals(s.getNoVip())"
                        + " ? Criteria.where(\"vipProfile\").is(null) : Criteria.where(\"vipProfile\").ne(null));"),
                repo);
        assertTrue(
                repo.contains("if (s.getNoVipKey() != null) and.add(Boolean.TRUE.equals(s.getNoVipKey())"
                        + " ? Criteria.where(\"vipProfile.profileId\").is(null)"
                        + " : Criteria.where(\"vipProfile.profileId\").ne(null));"),
                repo);

        String[] ktLog = new String[1];
        File kt = generate(model, "mongo", "ddd", "kotlin", false, false, ktLog);
        assertFalse(ktLog[0].contains("@searchFlag(noVip"), ktLog[0]);
        String ktRepo = found(kt, "CustomerRepository.kt");
        assertTrue(
                ktRepo.contains("if (s.noVip != null) and.add(if (s.noVip == true)"
                        + " Criteria.where(\"vipProfile\").`is`(null) else Criteria.where(\"vipProfile\").ne(null))"),
                ktRepo);
        assertTrue(
                ktRepo.contains("if (s.noVipKey != null) and.add(if (s.noVipKey == true)"
                        + " Criteria.where(\"vipProfile.profileId\").`is`(null)"
                        + " else Criteria.where(\"vipProfile.profileId\").ne(null))"),
                ktRepo);
    }

    // ---- helpers -----------------------------------------------------------------------------

    /** The properties a Java search DTO declares, in order. */
    private static List<String> properties(String dto) {
        List<String> out = new ArrayList<String>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*private [\\w.<>]+ (\\w+)(?:=[^;]*)?;")
                .matcher(dto);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** The first line holding text, with the given number of lines above and below it. */
    private static String around(String file, String text, int before, int after) {
        String[] lines = file.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].contains(text)) continue;
            StringBuilder sb = new StringBuilder();
            for (int j = Math.max(0, i - before); j <= Math.min(lines.length - 1, i + after); j++) {
                sb.append(lines[j]).append('\n');
            }
            return sb.toString();
        }
        return "(no " + text + ")";
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    private static File generate(
            String model, String mode, String architecture, String language, boolean ts, boolean v2) throws Exception {
        return generate(model, mode, architecture, language, ts, v2, new String[1]);
    }

    private static File generate(
            String model, String mode, String architecture, String language, boolean ts, boolean v2, String[] log)
            throws Exception {
        File project = Files.createTempDirectory("elcore-search-flag").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/library");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: library",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    entity: io.acme.library.entity",
                                "    dto: io.acme.library.dto",
                                "    repository: io.acme.library.repository",
                                "    service: io.acme.library.service",
                                "    control: io.acme.library.controller",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));

        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        int code;
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty(v2 ? "elasticore.rules.v2" : "elasticore.rules.v3", "true");
            if (ts) System.setProperty("elasticore.rules.ts", "true");
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            code = CheckedRun.run();
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
        log[0] = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log[0]);
        assertEquals(0, code, "the run failed: " + project + "\n" + log[0]);
        return project;
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(new File(project, "src/main"), fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String foundResource(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(new File(project, "src/main/resources"), fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void collect(File dir, String fileName, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, fileName, hits);
            else if (f.getName().equals(fileName)) hits.add(f);
        }
    }

    private static void delete(File root) throws IOException {
        if (!root.exists()) return;
        Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
