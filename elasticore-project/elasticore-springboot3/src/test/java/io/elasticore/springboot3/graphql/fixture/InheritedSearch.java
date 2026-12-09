package io.elasticore.springboot3.graphql.fixture;

import io.elasticore.springboot3.graphql.GraphQlDomain;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

import java.util.List;

/**
 * Issue 483: an entity that inherits a relation and an embedded value, each with its DTO type. Its DTO holds
 * BadgeDTO and SpotDTO; its search DTO holds them with the model's types, the entity Badge and the embedded
 * Spot, as the mapper reads them. The input types of both pairs would be named BadgeInput and SpotInput.
 */
public final class InheritedSearch {

    private InheritedSearch() {}

    @jakarta.persistence.Entity
    public static class Badge {
        @jakarta.persistence.Id
        private String badgeId;

        private String title;

        public String getBadgeId() {
            return badgeId;
        }

        public void setBadgeId(String badgeId) {
            this.badgeId = badgeId;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }
    }

    public static class BadgeDTO {
        private String badgeId;
        private String title;

        public String getBadgeId() {
            return badgeId;
        }

        public void setBadgeId(String badgeId) {
            this.badgeId = badgeId;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }
    }

    @jakarta.persistence.Embeddable
    public static class Spot {
        private String city;

        public String getCity() {
            return city;
        }

        public void setCity(String city) {
            this.city = city;
        }
    }

    public static class SpotDTO {
        private String city;

        public String getCity() {
            return city;
        }

        public void setCity(String city) {
            this.city = city;
        }
    }

    public static class ClientDTO {
        private Long clientId;
        private BadgeDTO badge;
        private SpotDTO spot;

        public Long getClientId() {
            return clientId;
        }

        public void setClientId(Long clientId) {
            this.clientId = clientId;
        }

        public BadgeDTO getBadge() {
            return badge;
        }

        public void setBadge(BadgeDTO badge) {
            this.badge = badge;
        }

        public SpotDTO getSpot() {
            return spot;
        }

        public void setSpot(SpotDTO spot) {
            this.spot = spot;
        }
    }

    public static class ClientSrchDTO {
        private String name;
        private Badge badge;
        private Spot spot;
        private List<Badge> badges;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public Badge getBadge() {
            return badge;
        }

        public void setBadge(Badge badge) {
            this.badge = badge;
        }

        public Spot getSpot() {
            return spot;
        }

        public void setSpot(Spot spot) {
            this.spot = spot;
        }

        public List<Badge> getBadges() {
            return badges;
        }

        public void setBadges(List<Badge> badges) {
            this.badges = badges;
        }
    }

    @Controller
    @GraphQlDomain("crm")
    public static class ClientGraphQlController {
        @QueryMapping("clients")
        public List<ClientDTO> clients(@Argument("search") ClientSrchDTO search) {
            return null;
        }

        @MutationMapping
        public ClientDTO createClient(@Argument("input") ClientDTO input) {
            return input;
        }
    }
}
