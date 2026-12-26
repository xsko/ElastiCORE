package io.elasticore.springboot3.mapper.sorts;

import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A model with every kind of path a search can sort by. */
public final class Sorts {

    private Sorts() {}

    @Entity(name = "SortArea")
    public static class Area {
        @Id
        public Long areaId;

        public String name;
    }

    @Entity(name = "SortRack")
    public static class Rack {
        @Id
        public Long rackId;

        public String name;

        @ManyToOne
        public Area area;
    }

    @Embeddable
    public static class Place {
        public String spot;

        @ManyToOne
        @JoinColumn(name = "keeper_id")
        public Rack keeper;
    }

    @Entity(name = "SortReel")
    public static class Reel {
        @Id
        public Long reelId;

        public String title;

        @ManyToOne
        public Rack home;

        @ManyToOne(fetch = FetchType.LAZY)
        public Rack idle;

        @ManyToOne(optional = false)
        public Rack must;

        /** A relation read through the field that holds its key. */
        @ManyToOne
        @JoinColumn(name = "seenNo", insertable = false, updatable = false)
        public Rack seen;

        public Long seenNo;

        @Embedded
        public Place place;

        @OneToMany(mappedBy = "reel")
        public List<Knot> knots = new ArrayList<Knot>();
    }

    @Entity(name = "SortKnot")
    public static class Knot {
        @Id
        public Long knotId;

        @ManyToOne
        public Reel reel;
    }

    public static class PairKey implements Serializable {
        public Long one;
        public Long two;

        @Override
        public boolean equals(Object o) {
            return o instanceof PairKey
                    && Objects.equals(one, ((PairKey) o).one)
                    && Objects.equals(two, ((PairKey) o).two);
        }

        @Override
        public int hashCode() {
            return Objects.hash(one, two);
        }
    }

    @Entity(name = "SortPair")
    @IdClass(PairKey.class)
    public static class Pair {
        @Id
        public Long one;

        @Id
        public Long two;

        public String title;
    }

    @Embeddable
    public static class SlotKey implements Serializable {
        public Long one;
        public Long two;

        @Override
        public boolean equals(Object o) {
            return o instanceof SlotKey
                    && Objects.equals(one, ((SlotKey) o).one)
                    && Objects.equals(two, ((SlotKey) o).two);
        }

        @Override
        public int hashCode() {
            return Objects.hash(one, two);
        }
    }

    @Entity(name = "SortSlot")
    public static class Slot {
        @EmbeddedId
        public SlotKey key;

        public String title;
    }
}
