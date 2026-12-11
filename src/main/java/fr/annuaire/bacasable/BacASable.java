package fr.annuaire.bacasable;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import fr.annuaire.modele.Modele.Entite;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Le bac à sable de la démonstration en ligne.
 * <p>
 * Activé, il laisse un visiteur sans jeton créer des domaines, des champs, des fiches et des widgets,
 * pour essayer l'application. Trois garde-fous :
 * <ul>
 *   <li>ce qui existait à la dernière remise à zéro (les données d'exemple) est protégé : un visiteur
 *       ne peut ni le modifier ni le supprimer ;</li>
 *   <li>le volume est plafonné : nombre de domaines, de champs, de fiches, de widgets, longueur des textes,
 *       écritures par adresse et par jour ;</li>
 *   <li>la base est remise à zéro chaque nuit (voir {@link RemiseAZero}).</li>
 * </ul>
 * Le jeton d'administration lève toutes ces limites.
 */
@Component
public class BacASable {

    /** Attribut de requête posé par le filtre quand l'écriture vient d'un visiteur sans jeton. */
    public static final String ATTRIBUT_VISITEUR = "annuaire.visiteur";

    public record Limites(int ecrituresParAdresse, int ecrituresParJour, int domaines, int champsParDomaine,
                          int fiches, int widgets) {
    }

    /** Identifiants de ce qui existait à la dernière remise à zéro. */
    public record Proteges(Set<String> domaines, Set<String> champs, Set<String> fiches, Set<String> widgets) {
        public static final Proteges AUCUN = new Proteges(Set.of(), Set.of(), Set.of(), Set.of());
    }

    /** Ce que l'interface lit pour adapter ses écrans. */
    public record Etat(boolean actif, int heureRemise, Limites limites, Proteges proteges) {
    }

    /** Une écriture de visiteur refusée, avec le statut HTTP et un message lisible. */
    public static class Refus extends RuntimeException {
        private final HttpStatus statut;

        public Refus(HttpStatus statut, String message) {
            super(message);
            this.statut = statut;
        }

        public HttpStatus statut() {
            return statut;
        }
    }

    /** Taille maximale du corps d'une requête de visiteur : une fiche tient en quelques centaines d'octets. */
    public static final long CORPS_MAX = 16 * 1024;

    private static final int TEXTE_COURT = 120;
    private static final int TEXTE_CHAMP = 200;

    private final boolean actif;
    private final int heureRemise;
    private final Limites limites;
    private volatile Proteges proteges = Proteges.AUCUN;
    private final Map<String, AtomicInteger> parAdresse = new ConcurrentHashMap<>();
    private final AtomicInteger total = new AtomicInteger();

    public BacASable(@Value("${annuaire.bac-a-sable.actif:false}") boolean actif,
                     @Value("${annuaire.bac-a-sable.heure:3}") int heureRemise,
                     @Value("${annuaire.bac-a-sable.ecritures-par-adresse:60}") int ecrituresParAdresse,
                     @Value("${annuaire.bac-a-sable.ecritures-par-jour:1500}") int ecrituresParJour,
                     @Value("${annuaire.bac-a-sable.domaines:10}") int domaines,
                     @Value("${annuaire.bac-a-sable.champs-par-domaine:15}") int champsParDomaine,
                     @Value("${annuaire.bac-a-sable.fiches:150}") int fiches,
                     @Value("${annuaire.bac-a-sable.widgets:20}") int widgets) {
        this.actif = actif;
        this.heureRemise = heureRemise;
        this.limites = new Limites(ecrituresParAdresse, ecrituresParJour, domaines, champsParDomaine, fiches, widgets);
    }

    public boolean actif() {
        return actif;
    }

    public Etat etat() {
        return new Etat(actif, heureRemise, limites, actif ? proteges : Proteges.AUCUN);
    }

    public static boolean visiteur(HttpServletRequest requete) {
        return Boolean.TRUE.equals(requete.getAttribute(ATTRIBUT_VISITEUR));
    }

    /** Appelé après chaque remise à zéro : ce qui existe devient protégé, les compteurs repartent à zéro. */
    public void nouvelleJournee(Proteges existants) {
        this.proteges = existants;
        parAdresse.clear();
        total.set(0);
    }

    /** Compte une écriture de visiteur. Refus 429 au-delà des limites du jour. */
    public void compterEcriture(String adresse) {
        // Le plafond global passe en premier : il borne aussi la taille de la table des adresses.
        if (total.incrementAndGet() > limites.ecrituresParJour()) {
            throw new Refus(HttpStatus.TOO_MANY_REQUESTS,
                    "La démonstration a reçu beaucoup d'essais aujourd'hui. Elle sera rouverte après la remise à zéro de "
                            + heureRemise + " h.");
        }
        int faites = parAdresse.computeIfAbsent(adresse, a -> new AtomicInteger()).incrementAndGet();
        if (faites > limites.ecrituresParAdresse()) {
            throw new Refus(HttpStatus.TOO_MANY_REQUESTS,
                    "Vous avez atteint les " + limites.ecrituresParAdresse() + " modifications permises aujourd'hui. "
                            + "Merci de votre essai ; tout est remis à zéro chaque nuit à " + heureRemise + " h.");
        }
    }

    // --- Règles appliquées aux visiteurs ---

    public void verifierCreationDomaine(int existants) {
        plafond(existants, limites.domaines(), "domaines");
    }

    public void verifierAjoutChamp(int champsDuDomaine) {
        plafond(champsDuDomaine, limites.champsParDomaine(), "champs dans ce domaine");
    }

    public void verifierRetraitChamp(String champ) {
        if (proteges.champs().contains(champ)) {
            throw protege("Ce champ fait partie des données d'exemple : il ne peut pas être retiré. "
                    + "Les champs que vous ajoutez peuvent l'être.");
        }
    }

    public void verifierCreationFiche(int existantes, Entite saisie) {
        plafond(existantes, limites.fiches(), "fiches");
        verifierTextes(saisie);
    }

    public void verifierModificationFiche(String id, Entite saisie) {
        if (proteges.fiches().contains(id)) {
            throw protege("Les fiches d'exemple sont protégées. Créez une fiche pour essayer, "
                    + "par exemple avec le champ que vous venez d'ajouter.");
        }
        verifierTextes(saisie);
    }

    public void verifierSuppressionFiche(String id) {
        if (proteges.fiches().contains(id)) {
            throw protege("Les fiches d'exemple sont protégées : seules celles que vous créez peuvent être supprimées.");
        }
    }

    public void verifierCreationWidget(int existants, java.util.List<String> origines) {
        plafond(existants, limites.widgets(), "widgets");
        if (origines != null) {
            if (origines.size() > 5) {
                throw new Refus(HttpStatus.UNPROCESSABLE_ENTITY, "Cinq sites autorisés au plus dans la démonstration.");
            }
            origines.forEach(o -> longueur(o, TEXTE_CHAMP, "Une adresse de site"));
        }
    }

    public void verifierSuppressionWidget(UUID id) {
        if (proteges.widgets().contains(id.toString())) {
            throw protege("Ce widget fait partie des données d'exemple : il ne peut pas être supprimé.");
        }
    }

    private void verifierTextes(Entite e) {
        longueur(e.nom(), TEXTE_COURT, "Le nom");
        longueur(e.commune(), TEXTE_COURT, "La commune");
        if (e.domaines() != null && e.domaines().size() > limites.domaines()) {
            throw new Refus(HttpStatus.UNPROCESSABLE_ENTITY, "Trop de domaines sur la fiche.");
        }
        if (e.champs() != null) {
            e.champs().values().forEach(v -> longueur(v == null ? null : v.toString(), TEXTE_CHAMP, "Une valeur"));
        }
    }

    private static void longueur(String texte, int max, String nom) {
        if (texte != null && texte.length() > max) {
            throw new Refus(HttpStatus.UNPROCESSABLE_ENTITY,
                    nom + " dépasse " + max + " caractères dans la démonstration.");
        }
    }

    private static void plafond(int existants, int max, String quoi) {
        if (existants >= max) {
            throw new Refus(HttpStatus.UNPROCESSABLE_ENTITY,
                    "La démonstration est limitée à " + max + " " + quoi + ". Elle est remise à zéro chaque nuit.");
        }
    }

    private static Refus protege(String message) {
        return new Refus(HttpStatus.FORBIDDEN, message);
    }
}
