package io.elasticore.springboot3.entity.written;

import io.elasticore.springboot3.domain.Money;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.SQLRestriction;

/** Every attribute that is stored as another thing than it was set to, or is not the entity's to write. */
@Entity
@SQLRestriction("gone = 0")
public class WrDeed {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public int gone;

    @Column(precision = 8, scale = 3)
    public BigDecimal rate;

    @Column(precision = 10, scale = 2)
    @Convert(converter = Money.JpaConverter.class)
    public Money price;

    public Instant heldAt;

    @Column(columnDefinition = "time")
    public LocalTime opensAt;

    @Column(precision = 10, scale = 0)
    public BigDecimal whole;

    public BigDecimal plain;

    @Embedded
    public Home home;

    @Formula("gone + 7")
    public Integer computed;

    @Column(name = "goods_id")
    public Long goodsId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "goods_id", insertable = false, updatable = false)
    public Goods goods;

    @Column(name = "stamp_id")
    public Long stampId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "stamp_id", insertable = false, updatable = false)
    public Stamp stamp;

    @Column(name = "label_id")
    public Long labelId;

    @ManyToOne
    @JoinColumn(name = "label_id", insertable = false, updatable = false)
    public Label label;

    @OneToMany(mappedBy = "deed", cascade = CascadeType.ALL, orphanRemoval = true)
    public List<Part> parts;

    @OneToOne(cascade = CascadeType.ALL)
    public Seal seal;

    @Version
    public Long version;

    @Embeddable
    public static class Home {
        public String city;

        @Column(name = "home_fee", precision = 8, scale = 1)
        public BigDecimal fee;

        @Column(name = "home_till", columnDefinition = "time")
        public LocalTime till;
    }

    @Entity(name = "WrGoods")
    public static class Goods {
        @Id
        private Long id;

        private String name;

        protected Goods() {}

        public Goods(Long id, String name) {
            this.id = id;
            this.name = name;
        }

        public Long getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    @Entity(name = "WrLabel")
    @SQLRestriction("gone = 0")
    public static class Label {
        @Id
        public Long id;

        public int gone;
    }

    /** Hibernate makes no proxy of a final class. */
    @Entity(name = "WrStamp")
    @SQLRestriction("gone = 0")
    public static final class Stamp {
        @Id
        public Long id;

        public int gone;
    }

    @Entity(name = "WrPart")
    public static class Part {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        public Long id;

        @ManyToOne
        public WrDeed deed;

        @Column(precision = 8, scale = 3)
        public BigDecimal share;

        @Formula("share * 2")
        public BigDecimal twice;
    }

    @Entity(name = "WrSeal")
    public static class Seal {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        public Long id;

        @Column(precision = 8, scale = 3)
        public BigDecimal weight;
    }
}
