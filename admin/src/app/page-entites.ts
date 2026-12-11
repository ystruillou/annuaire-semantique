import { Component, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { FormsModule } from '@angular/forms';

import { Api, BacASable, Champ, Domaine, Entite, Resultat, messageErreur } from './api';

function ficheVide(domaine: string): Entite {
  return {
    id: null, nom: '', siren: null, commune: null, codePostal: null,
    latitude: null, longitude: null, domaines: domaine ? [domaine] : [], champs: {},
  };
}

/**
 * Recherche et saisie des fiches. Le formulaire n'a aucun champ de domaine écrit en dur :
 * il est construit à partir des champs que l'administrateur a définis dans l'ontologie.
 */
@Component({
  selector: 'app-page-entites',
  imports: [FormsModule],
  template: `
    <div class="entete-page">
      <div>
        <h2>Fiches</h2>
        <p class="aide">Le formulaire d'une fiche n'a aucun champ de domaine écrit dans le code : il est construit
          à partir des champs définis dans « Domaines et champs ». Un champ que vous y ajoutez apparaît ici aussitôt.</p>
      </div>
      <button type="button" class="principal" (click)="nouvelle()">+ Nouvelle fiche</button>
    </div>
    @if (erreur()) { <p class="erreur" role="alert">{{ erreur() }}</p> }
    @if (succes()) { <p class="succes" role="status">{{ succes() }}</p> }

    @if (fiche(); as f) {
      <section class="carte formulaire-fiche" #formulaire tabindex="-1" aria-labelledby="titre-fiche">
        <h3 id="titre-fiche">{{ !f.id ? 'Nouvelle fiche' : bac.protege('fiches', f.id) ? "Fiche d'exemple" : 'Modifier la fiche' }}</h3>
        @if (bac.protege('fiches', f.id)) {
          <p class="info">Les fiches d'exemple sont protégées dans la démonstration.
            Pour essayer un champ que vous avez ajouté, <button type="button" class="lien" (click)="nouvelle()">créez une fiche</button>.</p>
        }

        @if (!f.id) {
          <form class="ligne" (ngSubmit)="chercherSirene()">
            <label class="large">Préremplir depuis le répertoire Sirene (nom ou SIREN)
              <input name="sirene" [(ngModel)]="texteSirene" minlength="3">
            </label>
            <button type="submit" class="discret">Chercher dans Sirene</button>
          </form>
          @if (propositions().length) {
            <ul class="propositions">
              @for (p of propositions(); track p.siren) {
                <li><button type="button" class="discret" (click)="reprendre(p)">Reprendre</button>
                  {{ p.nom }} · {{ p.siren }} · {{ p.codePostal }} {{ p.commune }}</li>
              }
            </ul>
          }
        }

        <form class="grille" (ngSubmit)="enregistrer()">
          <label class="large">Nom <input name="nom" id="nom-fiche" [(ngModel)]="f.nom" required></label>
          <label>SIREN <input name="siren" [(ngModel)]="f.siren" maxlength="9"></label>
          <label>Code postal <input name="cp" [(ngModel)]="f.codePostal" maxlength="5"></label>
          <label>Commune <input name="commune" [(ngModel)]="f.commune"></label>
          <label>Latitude <input type="number" step="any" name="lat" [(ngModel)]="f.latitude"></label>
          <label>Longitude <input type="number" step="any" name="lon" [(ngModel)]="f.longitude"></label>

          <fieldset class="large">
            <legend>Domaines</legend>
            @for (d of domaines(); track d.id) {
              <label class="case">
                <input type="checkbox" [name]="'dom-' + d.id" [checked]="f.domaines.includes(d.id)"
                       (change)="basculer(f, d.id)"> {{ d.libelle }}
              </label>
            }
          </fieldset>

          @for (d of domainesDe(f); track d.id) {
            <div class="large champs-domaine">
              <p class="titre-champs">Champs du domaine {{ d.libelle }}</p>
              @if (!d.champs.length) { <p class="aide">Ce domaine n'a pas encore de champ.</p> }
              <div class="grille">
              @for (c of d.champs; track c.id) {
            <label>
              <span>{{ c.libelle }}
                @if (ajoute(c)) { <span class="pastille nouveau" title="Champ ajouté pendant votre essai">ajouté</span> }
                @if (c.facette) { <span class="pastille" title="Sert de filtre dans la recherche">filtre</span> }
              </span>
              @switch (c.type) {
                @case ('NOMBRE') { <input type="number" step="1" [name]="c.id" [(ngModel)]="f.champs[c.id]"> }
                @case ('OUI_NON') {
                  <select [name]="c.id" [(ngModel)]="f.champs[c.id]">
                    <option [ngValue]="undefined"></option>
                    <option [ngValue]="true">oui</option>
                    <option [ngValue]="false">non</option>
                  </select>
                }
                @default { <input [name]="c.id" [(ngModel)]="f.champs[c.id]"> }
              }
            </label>
              }
              </div>
            </div>
          } @empty {
            <p class="large info">Cochez un domaine ci-dessus : ses champs s'affichent ici.</p>
          }

          <p class="large actions">
            @if (!bac.protege('fiches', f.id)) { <button type="submit">Enregistrer</button> }
            <button type="button" class="discret" (click)="fiche.set(null)">Fermer</button>
            @if (f.id && !bac.protege('fiches', f.id)) {
              <button type="button" class="danger" (click)="supprimer(f)">Supprimer</button>
            }
          </p>
        </form>
      </section>
    }

    <section class="carte">
      <form class="ligne" (ngSubmit)="chercher(0)">
        <label class="large">Recherche <input type="search" name="texte" [(ngModel)]="texte"></label>
        <label>Domaine
          <select name="domaine" [(ngModel)]="domaine" (ngModelChange)="changerDomaine()">
            <option value="">Tous</option>
            @for (d of domaines(); track d.id) { <option [value]="d.id">{{ d.libelle }}</option> }
          </select>
        </label>
        @for (f of resultat().facettes; track f.champ) {
          <label>{{ f.libelle }}
            <select [name]="'f-' + f.champ" [ngModel]="filtres[f.champ] ?? ''" (ngModelChange)="filtrer(f.champ, $event)">
              <option value="">Tout</option>
              @for (v of f.valeurs; track v.valeur) { <option [value]="v.valeur">{{ v.valeur }} ({{ v.nombre }})</option> }
            </select>
          </label>
        }
        <button type="submit">Chercher</button>
      </form>
      @if (!domaine) {
        <p class="aide">Choisissez un domaine pour filtrer aussi sur ses champs (ceux marqués « filtre »).</p>
      }

      <table>
        <thead><tr><th>Nom</th><th>Commune</th><th>Domaines</th><th></th></tr></thead>
        <tbody>
          @for (e of resultat().entites; track e.id) {
            <tr [class.choisie]="fiche()?.id === e.id">
              <td>{{ e.nom }} @if (bac.protege('fiches', e.id)) { <span class="pastille">exemple</span> }</td>
              <td>{{ e.codePostal }} {{ e.commune }}</td>
              <td>{{ e.domaines.join(', ') }}</td>
              <td class="droite"><button type="button" class="discret" (click)="ouvrir(e)">
                {{ bac.protege('fiches', e.id) ? 'Consulter' : 'Modifier' }}</button></td>
            </tr>
          } @empty {
            <tr><td colspan="4" class="aide">Aucun résultat.</td></tr>
          }
        </tbody>
      </table>
      <p class="pied">
        {{ resultat().total }} fiche{{ resultat().total > 1 ? 's' : '' }} · page {{ page() + 1 }} sur {{ pages() }}
        <button type="button" class="discret" [disabled]="page() === 0" (click)="chercher(page() - 1)">Précédent</button>
        <button type="button" class="discret" [disabled]="page() >= pages() - 1" (click)="chercher(page() + 1)">Suivant</button>
      </p>
    </section>

  `,
})
export class PageEntites {
  private readonly api = inject(Api);
  protected readonly bac = inject(BacASable);
  protected readonly succes = signal('');
  private readonly formulaire = viewChild<ElementRef<HTMLElement>>('formulaire');

  protected readonly domaines = signal<Domaine[]>([]);
  protected readonly resultat = signal<Resultat>({ total: 0, entites: [], facettes: [] });
  protected readonly page = signal(0);
  protected readonly pages = computed(() => Math.max(1, Math.ceil(this.resultat().total / 20)));
  protected readonly fiche = signal<Entite | null>(null);
  protected readonly propositions = signal<Entite[]>([]);
  protected readonly erreur = signal('');

  protected texte = '';
  protected domaine = '';
  protected filtres: Record<string, string> = {};
  protected texteSirene = '';

  constructor() {
    // Lien « créer une fiche avec ce champ » depuis la page des domaines : ?nouvelle=<domaine>.
    const demande = inject(ActivatedRoute).snapshot.queryParamMap.get('nouvelle');
    this.api.domaines().subscribe({
      next: liste => {
        this.domaines.set(liste);
        if (demande && liste.some(d => d.id === demande)) {
          this.domaine = demande;
          this.chercher(0);
          this.nouvelle();
        }
      },
      error: e => { this.succes.set(''); this.erreur.set(messageErreur(e)); },
    });
    this.chercher(0);
  }

  protected domainesDe(f: Entite): Domaine[] {
    return this.domaines().filter(d => f.domaines.includes(d.id));
  }

  /** Champ ajouté depuis la dernière remise à zéro de la démonstration. */
  protected ajoute(c: Champ): boolean {
    const etat = this.bac.etat();
    return !!etat?.actif && !etat.proteges.champs.includes(c.id);
  }

  /** Les champs à afficher : ceux des domaines cochés sur la fiche. */
  protected champsDe(f: Entite): Champ[] {
    return this.domaines().filter(d => f.domaines.includes(d.id)).flatMap(d => d.champs);
  }

  protected changerDomaine(): void {
    this.filtres = {};
    this.chercher(0);
  }

  protected filtrer(champ: string, valeur: string): void {
    this.filtres = { ...this.filtres, [champ]: valeur };
    this.chercher(0);
  }

  protected chercher(page: number): void {
    this.api.chercher(this.texte, this.domaine, this.filtres, page).subscribe({
      next: r => { this.erreur.set(''); this.page.set(page); this.resultat.set(r); },
      error: e => { this.succes.set(''); this.erreur.set(messageErreur(e)); },
    });
  }

  protected nouvelle(): void {
    this.propositions.set([]);
    // Un domaine coché d'office : sans domaine, le formulaire n'aurait aucun champ propre.
    this.fiche.set(ficheVide(this.domaine || this.domaines()[0]?.id || ''));
    this.montrerFormulaire();
  }

  /** Le formulaire est en haut de page : on l'amène à l'écran et on place le curseur dans le nom. */
  private montrerFormulaire(): void {
    setTimeout(() => {
      this.formulaire()?.nativeElement.scrollIntoView({ behavior: 'smooth', block: 'start' });
      document.getElementById('nom-fiche')?.focus({ preventScroll: true });
    });
  }

  protected ouvrir(e: Entite): void {
    // La fiche est relue dans la base RDF, qui fait foi : la liste vient de l'index et peut dater.
    if (!e.id) return;
    this.api.entite(e.id).subscribe({
      next: f => { this.erreur.set(''); this.fiche.set({ ...f, champs: { ...f.champs } }); this.montrerFormulaire(); },
      error: err => this.erreur.set(messageErreur(err)),
    });
  }

  protected basculer(f: Entite, domaine: string): void {
    const domaines = f.domaines.includes(domaine) ? f.domaines.filter(d => d !== domaine) : [...f.domaines, domaine];
    this.fiche.set({ ...f, domaines });
  }

  protected chercherSirene(): void {
    this.api.sirene(this.texteSirene).subscribe({
      next: liste => { this.erreur.set(''); this.propositions.set(liste); },
      error: e => { this.succes.set(''); this.erreur.set(messageErreur(e)); },
    });
  }

  protected reprendre(p: Entite): void {
    const f = this.fiche();
    if (!f) return;
    this.fiche.set({ ...f, nom: p.nom, siren: p.siren, commune: p.commune, codePostal: p.codePostal,
      latitude: p.latitude, longitude: p.longitude });
    this.propositions.set([]);
  }

  protected enregistrer(): void {
    const f = this.fiche();
    if (!f) return;
    // Seuls les champs des domaines cochés sont envoyés ; les valeurs vides sont écartées.
    const permis = new Set(this.champsDe(f).map(c => c.id));
    const champs: Record<string, unknown> = {};
    for (const [id, valeur] of Object.entries(f.champs)) {
      if (permis.has(id) && valeur !== null && valeur !== undefined && valeur !== '') champs[id] = valeur;
    }
    this.api.enregistrer({ ...f, champs }).subscribe({
      next: e => {
        this.fiche.set(null);
        // La liste passe sur le domaine de la fiche : ses filtres, dont un champ tout juste ajouté, s'affichent.
        if (!this.domaine && e.domaines.length) this.domaine = e.domaines[0];
        this.filtres = {};
        this.chercher(0);
        const filtres = this.domainesDe(e).flatMap(d => d.champs)
          .filter(c => c.facette && e.champs[c.id] !== undefined).map(c => `« ${c.libelle} »`);
        this.succes.set(`Fiche « ${e.nom} » enregistrée et indexée.`
          + (filtres.length ? ` Essayez le filtre ${filtres.join(', ')} au-dessus de la liste.` : ''));
        window.scrollTo({ top: 0, behavior: 'smooth' });
      },
      error: e => { this.succes.set(''); this.erreur.set(messageErreur(e)); },
    });
  }

  protected supprimer(f: Entite): void {
    if (!f.id || !confirm(`Supprimer la fiche « ${f.nom} » ?`)) return;
    this.api.supprimer(f.id).subscribe({
      next: () => { this.fiche.set(null); this.chercher(0); this.succes.set(`Fiche « ${f.nom} » supprimée.`); },
      error: e => { this.succes.set(''); this.erreur.set(messageErreur(e)); },
    });
  }
}
