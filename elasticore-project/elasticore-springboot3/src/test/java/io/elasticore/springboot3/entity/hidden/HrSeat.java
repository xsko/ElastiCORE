package io.elasticore.springboot3.entity.hidden;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.ManyToOne;
import java.io.Serializable;
import java.util.Objects;
import org.hibernate.annotations.SQLRestriction;

/** A row with a key of two fields that its filter may hide, and one that names it. */
@Entity
@IdClass(HrSeat.Key.class)
@SQLRestriction("gone = 0")
public class HrSeat {
    @Id
    private String hall;

    @Id
    private Integer no;

    private int gone;

    protected HrSeat() {}

    public HrSeat(String hall, Integer no, int gone) {
        this.hall = hall;
        this.no = no;
        this.gone = gone;
    }

    public Integer getNo() {
        return no;
    }

    public static class Key implements Serializable {
        private String hall;
        private Integer no;

        @Override
        public boolean equals(Object o) {
            return o instanceof Key key && Objects.equals(hall, key.hall) && Objects.equals(no, key.no);
        }

        @Override
        public int hashCode() {
            return Objects.hash(hall, no);
        }
    }

    @Entity
    public static class Ticket {
        @Id
        private Long id;

        @ManyToOne(fetch = FetchType.LAZY)
        private HrSeat seat;

        protected Ticket() {}

        public Ticket(Long id, HrSeat seat) {
            this.id = id;
            this.seat = seat;
        }

        public HrSeat getSeat() {
            return seat;
        }
    }
}
