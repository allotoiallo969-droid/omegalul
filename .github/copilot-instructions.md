# Instructions de développement — OmegaLul RSMod OSRS

## Architecture

- Respecter l’architecture modulaire RSMod et la séparation entre `engine`, `api`, `content` et `server`.
- Pour le nouveau contenu de jeu, privilégier les scripts Kotlin et le module `content` approprié. Ne toucher au moteur (`engine`) que lorsqu’une évolution générique est réellement nécessaire.
- Réutiliser les API, événements, transactions et services déjà présents. Ne pas recréer un système existant.
- Avant d’utiliser une classe ou une API, vérifier directement dans le dépôt sa définition, sa signature, son comportement et ses appelants. Ne pas déduire qu’une fonctionnalité existe à partir du seul nom d’une classe.
- Respecter les conventions Kotlin, l’injection Guice, les références de types du cache, les patterns `PluginScript`/`PluginModule` et l’organisation du module concerné.

## Protection du projet

- Ne jamais supprimer ou remplacer du code fonctionnel sans justification explicite et vérifiée.
- Ne jamais modifier le cache OSRS sans autorisation.
- Ne jamais modifier les configurations réseau ni les clés RSA sans autorisation.
- Ne jamais supprimer les sauvegardes ni effectuer de restauration destructive sans autorisation.
- Ne jamais lancer de commandes Git destructrices (notamment `reset --hard`, `checkout` destructif ou nettoyage de fichiers).
- Préserver toutes les modifications préexistantes, y compris les fichiers non suivis. Ne pas les restaurer, écraser ou supprimer.
- Ne pas lancer le serveur, l’installation ou une tâche susceptible de mettre à jour le cache sans autorisation préalable.

## Développement et validation

- Analyser le code et les tests existants avant toute implémentation; suivre les interactions depuis leur enregistrement jusqu’à leur traitement.
- Ajouter le contenu dans le module approprié et réutiliser les mécanismes de l’API avant d’envisager une modification du moteur.
- Préférer des changements petits, ciblés et cohérents; éviter les modifications sans rapport et les changements inutiles dans RSMod.
- Ajouter des tests ciblés lorsque c’est possible et exécuter les vérifications pertinentes, notamment la compilation des modules concernés.
- Une compilation réussie ne prouve pas qu’une fonctionnalité fonctionne en jeu. Distinguer les tests automatisés, les vérifications de code et les essais réellement effectués en jeu.

## Travail avec l’utilisateur

- Expliquer les changements proposés et identifier les fichiers concernés.
- Demander l’autorisation avant toute modification risquée ou protégée par les règles ci-dessus.
- Distinguer explicitement les faits vérifiés des hypothèses et des comportements qui restent à tester.
- Après chaque intervention, résumer les fichiers modifiés, les validations exécutées, les tests non exécutés et les problèmes connus.
