package fr.annuaire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import fr.annuaire.api.JetonAdministration;
import fr.annuaire.bacasable.BacASable;
import fr.annuaire.bacasable.BacASable.Proteges;
import fr.annuaire.bacasable.BacASable.Refus;
import fr.annuaire.modele.Modele.Entite;

/** Le bac à sable de la démonstration : ce qu'un visiteur sans jeton peut faire, et ce qui lui est refusé. */
class BacASableTests {

    // Jeton de test, valable seulement dans ces tests : il n'existe sur aucun serveur.
    private static final String JETON = "jeton-de-test-16-caracteres";

    private static final String FICHE_EXEMPLE = "fiche-exemple";
    private static final UUID WIDGET_EXEMPLE = UUID.randomUUID();

    private static BacASable bac(boolean actif, int parAdresse) {
        BacASable bac = new BacASable(actif, 3, parAdresse, 1500, 10, 15, 150, 20);
        bac.nouvelleJournee(new Proteges(Set.of("nautisme"), Set.of("nautisme-activite"), Set.of(FICHE_EXEMPLE),
                Set.of(WIDGET_EXEMPLE.toString())));
        return bac;
    }

    private static Entite fiche(String nom) {
        return new Entite(null, nom, null, "Brest", "29200", null, null, List.of("nautisme"),
                Map.of("nautisme-activite", "Voilerie"));
    }

    private static HttpStatus statut(Runnable r) {
        try {
            r.run();
            return HttpStatus.OK;
        } catch (Refus refus) {
            return refus.statut();
        }
    }

    // --- Règles ---

    @Test
    void lesDonneesExempleSontProtegees() {
        BacASable bac = bac(true, 60);
        assertThat(statut(() -> bac.verifierModificationFiche(FICHE_EXEMPLE, fiche("Vandale")))).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(statut(() -> bac.verifierSuppressionFiche(FICHE_EXEMPLE))).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(statut(() -> bac.verifierRetraitChamp("nautisme-activite"))).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(statut(() -> bac.verifierSuppressionWidget(WIDGET_EXEMPLE))).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void ceQuUnVisiteurCreeResteModifiable() {
        BacASable bac = bac(true, 60);
        assertThatCode(() -> bac.verifierModificationFiche("fiche-du-visiteur", fiche("Ma fiche"))).doesNotThrowAnyException();
        assertThatCode(() -> bac.verifierSuppressionFiche("fiche-du-visiteur")).doesNotThrowAnyException();
        assertThatCode(() -> bac.verifierRetraitChamp("nautisme-label")).doesNotThrowAnyException();
        assertThatCode(() -> bac.verifierSuppressionWidget(UUID.randomUUID())).doesNotThrowAnyException();
    }

    @Test
    void leVolumeEstPlafonne() {
        BacASable bac = bac(true, 60);
        assertThat(statut(() -> bac.verifierCreationDomaine(10))).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(statut(() -> bac.verifierAjoutChamp(15))).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(statut(() -> bac.verifierCreationFiche(150, fiche("X")))).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(statut(() -> bac.verifierCreationWidget(20, List.of()))).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(statut(() -> bac.verifierCreationWidget(2, List.of("a", "b", "c", "d", "e", "f"))))
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(statut(() -> bac.verifierCreationFiche(8, fiche("x".repeat(121))))).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(statut(() -> bac.verifierCreationFiche(8, fiche("Ma fiche")))).isEqualTo(HttpStatus.OK);
    }

    @Test
    void lesEcrituresSontComptéesParAdresseEtRemisesAZeroLaNuit() {
        BacASable bac = bac(true, 2);
        bac.compterEcriture("203.0.113.7");
        bac.compterEcriture("203.0.113.7");
        assertThat(statut(() -> bac.compterEcriture("203.0.113.7"))).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(statut(() -> bac.compterEcriture("198.51.100.4"))).isEqualTo(HttpStatus.OK);

        bac.nouvelleJournee(Proteges.AUCUN);
        assertThat(statut(() -> bac.compterEcriture("203.0.113.7"))).isEqualTo(HttpStatus.OK);
    }

    @Test
    void sansBacASableRienNEstAnnonceCommeProtege() {
        assertThat(bac(false, 60).etat().proteges()).isEqualTo(Proteges.AUCUN);
        assertThat(bac(true, 60).etat().proteges().fiches()).containsExactly(FICHE_EXEMPLE);
    }

    // --- Filtre : qui peut écrire ---

    private static int passer(BacASable bac, String methode, String adresse, String entete, MockFilterChain suite)
            throws Exception {
        MockHttpServletRequest requete = new MockHttpServletRequest(methode, adresse);
        if (!"DELETE".equals(methode)) {
            requete.setContent("{}".getBytes());
        }
        if (entete != null) {
            requete.addHeader("Authorization", entete);
        }
        MockHttpServletResponse reponse = new MockHttpServletResponse();
        new JetonAdministration(JETON, bac).doFilter(requete, reponse, suite);
        return reponse.getStatus();
    }

    @Test
    void sansBacASableToutEcritureSansJetonEstRefusee() throws Exception {
        MockFilterChain suite = new MockFilterChain();
        assertThat(passer(bac(false, 60), "POST", "/api/domaines", null, suite)).isEqualTo(401);
        assertThat(suite.getRequest()).isNull();
    }

    @Test
    void unVisiteurEcritSurLesAdressesDEssai() throws Exception {
        BacASable bac = bac(true, 60);
        for (String[] cas : new String[][] {
                {"POST", "/api/domaines"}, {"POST", "/api/domaines/nautisme/champs"},
                {"DELETE", "/api/domaines/nautisme/champs/nautisme-label"}, {"POST", "/api/entites"},
                {"PUT", "/api/entites/abc"}, {"DELETE", "/api/entites/abc"}, {"POST", "/api/widgets"},
                {"DELETE", "/api/widgets/" + UUID.randomUUID()}}) {
            MockFilterChain suite = new MockFilterChain();
            assertThat(passer(bac, cas[0], cas[1], null, suite)).as(cas[1]).isEqualTo(200);
            assertThat(BacASable.visiteur((jakarta.servlet.http.HttpServletRequest) suite.getRequest())).isTrue();
        }
    }

    @Test
    void unVisiteurNePeutPasReconstruireLIndexNiContournerLesAdresses() throws Exception {
        BacASable bac = bac(true, 60);
        assertThat(passer(bac, "POST", "/api/index/reconstruire", null, new MockFilterChain())).isEqualTo(401);
        assertThat(passer(bac, "POST", "/api/entites;x=1", null, new MockFilterChain())).isEqualTo(401);
        assertThat(passer(bac, "POST", "/api/domaines/a/b/champs", null, new MockFilterChain())).isEqualTo(401);
    }

    @Test
    void unCorpsTropGrosOuDeTailleInconnueEstRefuse() throws Exception {
        BacASable bac = bac(true, 60);
        MockHttpServletRequest gros = new MockHttpServletRequest("POST", "/api/entites");
        gros.setContent(new byte[(int) BacASable.CORPS_MAX + 1]);
        MockHttpServletResponse reponse = new MockHttpServletResponse();
        new JetonAdministration(JETON, bac).doFilter(gros, reponse, new MockFilterChain());
        assertThat(reponse.getStatus()).isEqualTo(413);

        // Sans corps ni longueur annoncée (envoi par morceaux), une création est refusée.
        assertThat(passerSansCorps(bac, "POST", "/api/entites")).isEqualTo(413);
    }

    private static int passerSansCorps(BacASable bac, String methode, String adresse) throws Exception {
        MockHttpServletResponse reponse = new MockHttpServletResponse();
        new JetonAdministration(JETON, bac).doFilter(new MockHttpServletRequest(methode, adresse), reponse,
                new MockFilterChain());
        return reponse.getStatus();
    }

    @Test
    void unJetonFauxResteRefuseMemeAvecLeBacASable() throws Exception {
        assertThat(passer(bac(true, 60), "POST", "/api/domaines", "Bearer mauvais-jeton-de-16-car", new MockFilterChain()))
                .isEqualTo(401);
    }

    @Test
    void leJetonDAdministrationLeveLesRegles() throws Exception {
        MockFilterChain suite = new MockFilterChain();
        assertThat(passer(bac(true, 60), "POST", "/api/index/reconstruire", "Bearer " + JETON, suite)).isEqualTo(200);
        assertThat(BacASable.visiteur((jakarta.servlet.http.HttpServletRequest) suite.getRequest())).isFalse();
    }

    @Test
    void auDelaDeSaLimiteLeVisiteurRecoitUn429() throws Exception {
        BacASable bac = bac(true, 1);
        assertThat(passer(bac, "POST", "/api/entites", null, new MockFilterChain())).isEqualTo(200);
        MockHttpServletRequest requete = new MockHttpServletRequest("POST", "/api/entites");
        requete.setContent("{}".getBytes());
        MockHttpServletResponse reponse = new MockHttpServletResponse();
        new JetonAdministration(JETON, bac).doFilter(requete, reponse, new MockFilterChain());
        assertThat(reponse.getStatus()).isEqualTo(429);
        assertThat(reponse.getContentAsString()).contains("\"status\":429").contains("modifications permises");
    }
}
