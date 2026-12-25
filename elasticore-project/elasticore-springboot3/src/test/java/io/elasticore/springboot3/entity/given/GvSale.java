package io.elasticore.springboot3.entity.given;

import io.elasticore.springboot3.entity.ReadByGetter;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.hibernate.annotations.AttributeAccessor;

/** As the generator writes a reference an @abstract class declares: the key is mapped, the buyer is there to read. */
@Entity
public class GvSale {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long saleId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "buyer_id", insertable = false, updatable = false)
    private GvBuyer buyer;

    @Column(name = "buyer_id")
    @AttributeAccessor(strategy = ReadByGetter.class)
    private Long buyerId;

    public GvBuyer getBuyer() {
        return buyer;
    }

    public void setBuyer(GvBuyer buyer) {
        this.buyer = buyer;
        this.buyerId = buyer == null ? null : buyer.buyerId;
    }

    public Long getBuyerId() {
        return buyerId != null || buyer == null ? buyerId : buyer.buyerId;
    }
}
