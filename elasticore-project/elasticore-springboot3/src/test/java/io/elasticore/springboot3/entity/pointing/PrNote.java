package io.elasticore.springboot3.entity.pointing;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Version;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.SQLRestriction;

/** Points to a post, and its filter may hide it. */
@Entity
@SQLRestriction("gone = 0")
public class PrNote {
    @Id
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    private PrPost post;

    private int gone;

    private String deletedAt;

    private PrGrade grade;

    @Formula("gone * 2")
    private Integer twice;

    @Version
    private long version;

    protected PrNote() {}

    public PrNote(Long id, PrPost post, int gone, String deletedAt, PrGrade grade) {
        this.id = id;
        this.post = post;
        this.gone = gone;
        this.deletedAt = deletedAt;
        this.grade = grade;
    }

    public Long getId() {
        return id;
    }

    public Integer getTwice() {
        return twice;
    }
}
