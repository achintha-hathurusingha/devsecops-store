package com.devops.store.deal;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/** One line of a deal's history. Never changed after it is written. */
@Entity
@Immutable
@Table(name = "deal_events")
public class DealEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "deal_id", nullable = false)
    private Long dealId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DealStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DealParty actor;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(length = 500)
    private String note;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected DealEvent() {}

    DealEvent(Deal deal, DealParty actor, Long actorUserId, String note, Instant now) {
        this.dealId = deal.getId();
        this.status = deal.getStatus();
        this.actor = actor;
        this.actorUserId = actorUserId;
        this.note = note;
        this.createdAt = now;
    }

    public DealStatus getStatus() { return status; }
    public DealParty getActor() { return actor; }
    public String getNote() { return note; }
    public Instant getCreatedAt() { return createdAt; }
}
