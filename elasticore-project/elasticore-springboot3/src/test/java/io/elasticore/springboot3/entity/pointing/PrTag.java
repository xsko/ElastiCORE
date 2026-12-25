package io.elasticore.springboot3.entity.pointing;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import org.hibernate.annotations.SQLRestriction;

/** One table for the entity and one that extends it. */
@Entity
@SQLRestriction("gone = 0")
public class PrTag {
    @Id
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    private PrPost post;

    private int gone;

    protected PrTag() {}

    public PrTag(Long id, PrPost post, int gone) {
        this.id = id;
        this.post = post;
        this.gone = gone;
    }

    @Entity
    public static class Bold extends PrTag {
        private Integer weight;
    }
}
