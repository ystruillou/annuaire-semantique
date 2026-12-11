package fr.annuaire.bacasable;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.jena.update.UpdateFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import fr.annuaire.DonneesExemple;
import fr.annuaire.modele.Modele.Champ;
import fr.annuaire.modele.Modele.Domaine;
import fr.annuaire.modele.Modele.Entite;
import fr.annuaire.semantique.BaseRdf;
import fr.annuaire.semantique.Entites;
import fr.annuaire.semantique.Ontologies;
import fr.annuaire.semantique.Vocabulaire;
import fr.annuaire.widget.Widgets;

/**
 * Remet la démonstration dans son état d'origine : au démarrage, puis chaque nuit.
 * <p>
 * Les deux graphes RDF et les widgets sont vidés, les données d'exemple recréées et l'index reconstruit.
 * Ce qui vient d'être recréé devient protégé contre les visiteurs.
 * Sans bac à sable, cette classe ne fait rien.
 */
@Component
@Order(10)
public class RemiseAZero implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RemiseAZero.class);

    private final BacASable bac;
    private final BaseRdf base;
    private final Ontologies ontologies;
    private final Entites entites;
    private final Widgets widgets;
    private final DonneesExemple exemple;

    public RemiseAZero(BacASable bac, BaseRdf base, Ontologies ontologies, Entites entites, Widgets widgets,
                       DonneesExemple exemple) {
        this.bac = bac;
        this.base = base;
        this.ontologies = ontologies;
        this.entites = entites;
        this.widgets = widgets;
        this.exemple = exemple;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (bac.actif()) {
            remettre();
        }
    }

    @Scheduled(cron = "0 0 ${annuaire.bac-a-sable.heure:3} * * *", zone = "Europe/Paris")
    public void chaqueNuit() {
        if (bac.actif()) {
            remettre();
        }
    }

    public synchronized void remettre() {
        base.modifier(UpdateFactory.create("DROP SILENT GRAPH <" + Vocabulaire.GRAPHE_ONTOLOGIES + "> ; "
                + "DROP SILENT GRAPH <" + Vocabulaire.GRAPHE_DONNEES + ">"));
        widgets.toutSupprimer();
        exemple.remplir();

        Set<String> domaines = new HashSet<>();
        Set<String> champs = new HashSet<>();
        for (Domaine d : ontologies.domaines()) {
            domaines.add(d.id());
            d.champs().stream().map(Champ::id).forEach(champs::add);
        }
        Set<String> fiches = entites.toutes().stream().map(Entite::id).collect(Collectors.toSet());
        Set<String> lesWidgets = widgets.tous().stream().map(w -> w.getId().toString()).collect(Collectors.toSet());
        bac.nouvelleJournee(new BacASable.Proteges(Set.copyOf(domaines), Set.copyOf(champs), fiches, lesWidgets));
        log.info("Bac à sable remis à zéro : {} domaine(s), {} fiche(s), {} widget(s) protégés.",
                domaines.size(), fiches.size(), lesWidgets.size());
    }
}
