package io.elasticore.springboot3.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

/** The runtime's own SortableObject, which env.yml's interface.sortable may name. */
@DisplayName("SortableObject.getSort")
class SortableObjectTest {

    private record Search(String code, String column, Boolean ascending) implements SortableObject {
        @Override
        public String getSortCode() {
            return code;
        }

        @Override
        public String getSortColumn() {
            return column;
        }

        @Override
        public Boolean getSortAscending() {
            return ascending;
        }
    }

    @Test
    @DisplayName("a column without a direction is ascending")
    void aColumnWithoutADirection() {
        assertThat(new Search(null, "name", null).getSort()).isEqualTo(Sort.by(Sort.Order.asc("name")));
        assertThat(new Search(null, "name", true).getSort()).isEqualTo(Sort.by(Sort.Order.asc("name")));
        assertThat(new Search(null, "name", false).getSort()).isEqualTo(Sort.by(Sort.Order.desc("name")));
    }

    @Test
    @DisplayName("a sort code, and none at all")
    void aSortCode() {
        assertThat(new Search("name-,id+", null, null).getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("name"), Sort.Order.asc("id")));
        assertThat(new Search("", "", null).getSort()).isNull();
    }
}
