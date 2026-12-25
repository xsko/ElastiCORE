package io.elasticore.springboot3.entity.hidden;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;

/** A row that names cards: as an object, and by a key field with a read-only relation beside it. */
@Entity
public class HrLoan {
    @Id
    private Long id;

    private String note;

    @ManyToOne(fetch = FetchType.LAZY)
    private HrCard card;

    @Column(name = "pass_id")
    private Long passId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pass_id", insertable = false, updatable = false)
    private HrCard pass;

    @Embedded
    private Place place;

    /** A value object with a reference of its own. */
    @Embeddable
    public static class Place {
        private String street;

        @ManyToOne(fetch = FetchType.LAZY)
        private HrCard keeper;

        public Place() {}

        public Place(HrCard keeper) {
            this.keeper = keeper;
        }

        public HrCard getKeeper() {
            return keeper;
        }
    }

    public Place getPlace() {
        return place;
    }

    public void setPlace(Place place) {
        this.place = place;
    }

    protected HrLoan() {}

    public HrLoan(Long id, HrCard card, Long passId) {
        this.id = id;
        this.card = card;
        this.passId = passId;
    }

    public HrCard getCard() {
        return card;
    }

    public void setCard(HrCard card) {
        this.card = card;
    }

    public HrCard getPass() {
        return pass;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public void setPassId(Long passId) {
        this.passId = passId;
    }
}
