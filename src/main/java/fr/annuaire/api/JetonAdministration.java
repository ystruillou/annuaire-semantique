package fr.annuaire.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import fr.annuaire.bacasable.BacASable;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Protège les écritures de l'API.
 * <p>
 * Toute requête qui n'est pas une lecture (GET, HEAD, OPTIONS) doit porter l'en-tête
 * {@code Authorization: Bearer <jeton>}. Le navigateur n'ajoute jamais cet en-tête de lui-même :
 * un autre site ne peut donc pas déclencher une écriture à l'insu de l'administrateur.
 * Sans jeton configuré, toutes les écritures sont refusées.
 * <p>
 * Bac à sable activé : une requête <em>sans</em> en-tête {@code Authorization} peut écrire sur les seules
 * adresses de l'API prévues pour l'essai (domaines, champs, fiches, widgets). Elle est marquée comme venant
 * d'un visiteur, comptée, et soumise aux règles de {@link BacASable}. Un jeton présent mais faux reste refusé.
 */
@Component
public class JetonAdministration extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JetonAdministration.class);
    private static final Set<String> LECTURES = Set.of("GET", "HEAD", "OPTIONS");

    /** Les écritures ouvertes aux visiteurs. Ni « ; » ni « / » dans un identifiant : l'adresse est lue telle quelle. */
    private static final Pattern ESSAIS = Pattern.compile(
            "/api/(domaines(/[^/;]+/champs(/[^/;]+)?)?|entites(/[^/;]+)?|widgets(/[^/;]+)?)");

    private final byte[] jeton;
    private final BacASable bac;

    public JetonAdministration(@Value("${annuaire.admin.jeton:}") String jeton, BacASable bac) {
        this.bac = bac;
        this.jeton = jeton == null ? new byte[0] : jeton.strip().getBytes(StandardCharsets.UTF_8);
        if (this.jeton.length < 16) {
            log.warn("Jeton d'administration absent ou trop court (16 caractères au moins) : les écritures sont refusées.");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest requete) {
        // Refus par défaut : toute requête qui n'est pas une lecture exige le jeton, quel que soit son chemin.
        // On ne cherche pas à reconnaître « /api/ » dans l'adresse : une adresse déformée (point-virgule,
        // encodage) pourrait être lue autrement ici que par le routage.
        // Seule exception, comparée à l'identique : l'API GraphQL, qui ne propose que des lectures.
        return LECTURES.contains(requete.getMethod())
                || ("POST".equals(requete.getMethod()) && "/graphql".equals(requete.getRequestURI()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest requete, HttpServletResponse reponse, FilterChain suite)
            throws ServletException, IOException {
        String entete = requete.getHeader("Authorization");
        if (entete == null && bac.actif() && ESSAIS.matcher(requete.getRequestURI()).matches()) {
            // Corps de taille connue et bornée : un visiteur ne peut pas envoyer un document énorme.
            long taille = requete.getContentLengthLong();
            if (taille > BacASable.CORPS_MAX || (taille < 0 && !"DELETE".equals(requete.getMethod()))) {
                refuser(reponse, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "Requête trop volumineuse pour la démonstration.");
                return;
            }
            try {
                bac.compterEcriture(requete.getRemoteAddr());
            } catch (BacASable.Refus refus) {
                refuser(reponse, refus.statut().value(), refus.getMessage());
                return;
            }
            requete.setAttribute(BacASable.ATTRIBUT_VISITEUR, Boolean.TRUE);
            suite.doFilter(requete, reponse);
            return;
        }
        boolean valide = jeton.length >= 16 && entete != null && entete.startsWith("Bearer ")
                && MessageDigest.isEqual(jeton, entete.substring(7).strip().getBytes(StandardCharsets.UTF_8));
        if (!valide) {
            reponse.setHeader("WWW-Authenticate", "Bearer");
            refuser(reponse, HttpServletResponse.SC_UNAUTHORIZED, "Jeton d'administration requis.");
            return;
        }
        suite.doFilter(requete, reponse);
    }

    private static void refuser(HttpServletResponse reponse, int statut, String detail) throws IOException {
        reponse.setStatus(statut);
        reponse.setContentType("application/problem+json;charset=UTF-8");
        // Les messages sont écrits dans le code : seuls les guillemets et barres obliques sont à échapper.
        String json = detail.replace("\\", "\\\\").replace("\"", "\\\"");
        reponse.getWriter().write("{\"status\":" + statut + ",\"detail\":\"" + json + "\"}");
    }
}
