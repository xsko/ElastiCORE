package io.elasticore.springboot3.dto;

import io.elasticore.springboot3.validation.BadRequestException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The page a search asks for is bounded on both sides: a negative page, an empty one, or one larger than the
 * search's maximum (1000 unless the search DTO says otherwise) is a 400 - one request cannot read a whole table.
 */
class PageableObjectTest {

    /** A search DTO on the runtime's interface, as a project the init wizard made has them. */
    private static class Search implements PageableObject {
        private final int pageNumber;
        private final int pageSize;

        Search(int pageNumber, int pageSize) {
            this.pageNumber = pageNumber;
            this.pageSize = pageSize;
        }

        @Override
        public String getSortCode() {
            return "name+";
        }

        @Override
        public String getSortColumn() {
            return null;
        }

        @Override
        public Boolean getSortAscending() {
            return null;
        }

        @Override
        public int getPageNumber() {
            return pageNumber;
        }

        @Override
        public int getPageSize() {
            return pageSize;
        }
    }

    /** One whose search says its own maximum, as @expose(maxPageSize=50) writes it. */
    private static final class SmallSearch extends Search {
        SmallSearch(int pageSize) {
            super(0, pageSize);
        }

        @Override
        public int maxPageSize() {
            return 50;
        }
    }

    @Test
    @DisplayName("a page up to the maximum is the page asked for")
    void aPageUpToTheMaximum() {
        Pageable page = new Search(2, 1000).getPageable();
        assertThat(page.getPageNumber()).isEqualTo(2);
        assertThat(page.getPageSize()).isEqualTo(1000);
        assertThat(page.getSort().toString()).isEqualTo("name: ASC");
        assertThat(new Search(0, 1).getPageable().getPageSize()).isEqualTo(1);
        assertThat(new Search(0, 20).maxPageSize()).isEqualTo(1000);
    }

    @Test
    @DisplayName("a page larger than the maximum is a 400 that names both numbers")
    void aLargerPageIsRefused() {
        assertThatThrownBy(() -> new Search(0, 1001).getPageable())
                .isInstanceOf(BadRequestException.class)
                .hasMessage("pageSize must be at most 1000, not 1001");
        assertThatThrownBy(() -> new Search(0, 100000000).getPageable())
                .isInstanceOf(BadRequestException.class)
                .hasMessage("pageSize must be at most 1000, not 100000000");
    }

    @Test
    @DisplayName("a search DTO's own maximum is the one checked")
    void theDtosOwnMaximum() {
        assertThat(new SmallSearch(50).getPageable().getPageSize()).isEqualTo(50);
        assertThatThrownBy(() -> new SmallSearch(51).getPageable())
                .isInstanceOf(BadRequestException.class)
                .hasMessage("pageSize must be at most 50, not 51");
    }

    @Test
    @DisplayName("a negative page or an empty one is a 400")
    void aNegativePageOrAnEmptyOne() {
        assertThatThrownBy(() -> new Search(-1, 20).getPageable())
                .isInstanceOf(BadRequestException.class)
                .hasMessage("pageNumber must be 0 or more, not -1");
        assertThatThrownBy(() -> new Search(0, 0).getPageable())
                .isInstanceOf(BadRequestException.class)
                .hasMessage("pageSize must be 1 or more, not 0");
    }
}
