package io.elasticore.base.model.loader;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import io.elasticore.base.util.ConsoleLog;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code @searchFlag(<property>, <condition>)} as the loader reads it - one value, and a second one beside it as
 * a sibling - and the 2.x generator, which writes no flag, saying so; the rule engine says nothing here.
 */
public class SearchFlagAnnotationTest {

    @Test
    public void aFlagIsOneValueAndASecondIsItsSibling() {
        Field f = new Loader()
                .parseFieldLine(
                        "items", "List<LoanItem> @searchFlag(noItems, isEmpty) @searchFlag(withItems, isNotEmpty)");
        Annotation a = f.getAnnotation("searchflag");
        assertEquals("noItems, isEmpty", a.getValue());
        assertEquals(2, a.getSiblings().size());
        assertEquals("withItems, isNotEmpty", a.getSiblings().get(1).getValue());
    }

    @Test
    public void theTwoXGeneratorSaysItWritesNoFlag() {
        Map<String, String> fields = new LinkedHashMap<String, String>();
        fields.put("returnedDate", "date @searchFlag(notReturned, isNull)");
        ConsoleLog.clearKey("DSL_WARN");
        BaseFieldType.ruleEngineTypes(true);
        try {
            new Loader().fields(fields);
        } finally {
            BaseFieldType.ruleEngineTypes(false);
        }
        assertEquals(0, ConsoleLog.countStoredLogkey("DSL_WARN"));

        new Loader().fields(fields);
        assertEquals(1, ConsoleLog.countStoredLogkey("DSL_WARN"));
        assertTrue(
                ConsoleLog.storedLogs("DSL_WARN")
                        .get(0)
                        .contains("Loan.returnedDate: @searchFlag is written by the 3.0 code only (elcore3)"),
                ConsoleLog.storedLogs("DSL_WARN").toString());
        ConsoleLog.clearKey("DSL_WARN");
    }

    private static class Loader extends AbstractModelLoader {
        void fields(Map<String, String> fields) {
            super.parseField(fields, "Loan", null);
        }

        @Override
        protected boolean isValidFieldName(String fieldName) {
            return true;
        }

        @Override
        public Field parseFieldLine(String fieldNm, String fieldLine) {
            return super.parseFieldLine(fieldNm, fieldLine, null);
        }
    }
}
