package io.elasticore.springboot3.entity.pointing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SecondaryTable;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.SQLRestriction;

/** Points by a field that holds the key, is kept in two tables, and has a time for its version. */
@Entity
@SecondaryTable(name = "PrReplyText")
@SQLRestriction("gone = 0")
public class PrReply {
    @Id
    private Long id;

    private Long postId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "postId", insertable = false, updatable = false)
    private PrPost post;

    private int gone;

    @Column(table = "PrReplyText")
    private String text;

    @Version
    private Instant version;

    protected PrReply() {}

    public PrReply(Long id, PrPost post, int gone, String text) {
        this.id = id;
        this.postId = 1L;
        this.post = post;
        this.gone = gone;
        this.text = text;
    }
}
