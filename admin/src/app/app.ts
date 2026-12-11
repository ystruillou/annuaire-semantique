import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { BacASable, Session } from './api';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, FormsModule],
  template: `
    <a class="evitement" href="#contenu">Aller au contenu</a>
    <header class="bandeau">
      <div class="conteneur">
        <div class="marque">
          <svg class="hermine" viewBox="0 0 24 28" aria-hidden="true">
            <circle cx="12" cy="3.2" r="2.6" /><circle cx="6.2" cy="7.4" r="2.6" /><circle cx="17.8" cy="7.4" r="2.6" />
            <path d="M12 9.5c-1.2 5.5-3.6 10.3-6.8 15.6 2.7-.5 4.9-2 6.8-4.2 1.9 2.2 4.1 3.7 6.8 4.2C15.6 19.8 13.2 15 12 9.5Z" />
          </svg>
          <div>
            <p class="surtitre">Démonstrateur · Java, RDF, SHACL, Elasticsearch</p>
            <h1>Annuaire sémantique</h1>
          </div>
        </div>
        <nav aria-label="Rubriques">
          <a routerLink="/domaines" routerLinkActive="actif">Domaines et champs</a>
          <a routerLink="/fiches" routerLinkActive="actif">Fiches</a>
          <a routerLink="/widgets" routerLinkActive="actif">Widgets</a>
          <a href="/demo.html" target="_blank" rel="noopener">Site partenaire <span aria-hidden="true">↗</span></a>
        </nav>
      </div>
    </header>

    @if (bac.visiteur()) {
      <aside class="essai" aria-label="Démonstration">
        <div class="conteneur">
          <strong>Démonstration ouverte.</strong>
          Vous pouvez ajouter des domaines, des champs, des fiches et des widgets, sans compte.
          Les éléments d'exemple sont protégés. Vos ajouts sont effacés chaque nuit à {{ bac.etat()?.heureRemise }} h.
        </div>
      </aside>
    }

    <div class="conteneur">
      <main id="contenu"><router-outlet /></main>
    </div>

    <footer class="pied-page">
      <div class="conteneur">
        <p>Projet personnel publié sous licence MIT. Les entreprises sont fictives ; les communes sont réelles.
          <a href="https://github.com/ystruillou/annuaire-semantique" rel="noopener">Code source</a></p>
        <details class="administration" [open]="!!session.jeton()">
          <summary>Accès administrateur</summary>
          <form (ngSubmit)="valider()">
            @if (session.jeton()) {
              <span>Jeton enregistré pour cet onglet : les limites de la démonstration sont levées.</span>
              <button type="button" class="discret" (click)="session.definir('')">Oublier le jeton</button>
            } @else {
              <label for="jeton">Jeton d'administration</label>
              <input id="jeton" type="password" name="jeton" [(ngModel)]="saisie" autocomplete="off">
              <button type="submit" class="discret">Utiliser</button>
            }
          </form>
        </details>
      </div>
    </footer>

  `,
})
export class App {
  protected readonly session = inject(Session);
  protected readonly bac = inject(BacASable);
  protected saisie = '';

  protected valider(): void {
    this.session.definir(this.saisie);
    this.saisie = '';
  }
}
