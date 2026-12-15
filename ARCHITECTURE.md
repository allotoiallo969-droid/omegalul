# Architecture technique

Ce document décrit l’architecture observée dans le dépôt OmegaLul/RSMod OSRS. Le dépôt annonce la révision 233 dans `README.md`; le contenu du cache local n’a pas été inspecté.

## Modules Gradle et responsabilités

Le `settings.gradle.kts` inclut les agrégateurs `api`, `content`, `engine` et `server`, puis découvre récursivement leurs sous-projets en recherchant les répertoires qui contiennent `build.gradle.kts`. Le build `build-logic` centralise les conventions Gradle. Le projet utilise Kotlin et requiert Java 21 ou ultérieur selon `README.md`.

| Agrégateur | Responsabilité observée | Exemples |
|---|---|---|
| `engine` | Mécanismes génériques du jeu et infrastructure des scripts/plugins | `engine/game`, `engine/events`, `engine/interact`, `engine/plugin`, `engine/map`, `engine/routefinder` |
| `api` | Services et interfaces réutilisables du serveur | `api/player`, `api/npc`, `api/invtx`, `api/combat`, `api/cache`, `api/account`, `api/db`, `api/script` |
| `content` | Contenu concret : interactions, interfaces, zones, compétences et voyages | `content/generic`, `content/interfaces`, `content/areas`, `content/skills`, `content/travel` |
| `server` | Application, installation, services et modules partagés | `server/app`, `server/install`, `server/services`, `server/shared` |

`server/shared/build.gradle.kts` ajoute comme dépendances les projets `content` qui ont un build Gradle, ainsi que les sous-projets API qui ne sont pas filtrés comme modules de test. Ainsi, un module de contenu doit être inclus par le build et son code doit être dans le chemin de scan pour être découvert à l’exécution.

## Démarrage du serveur

Le point d’entrée déclaré par `server/app/build.gradle.kts` est `org.rsmod.server.app.GameServerKt`. Dans `server/app/src/main/kotlin/org/rsmod/server/app/GameServer.kt`, `GameServer.run()` vérifie l’installation puis démarre l’application. `createInjector()` combine `GameServerModule` et les modules plugins chargés. `prepareGame()` prépare le cache, la carte, le résolveur de types, la configuration et les scripts. Enfin, `GameBootstrap` démarre les services enregistrés.

Le serveur peut exécuter des tâches de préparation d’installation si des ressources requises manquent. Le chemin de vérification du résolveur peut aussi synchroniser des configurations de cache, mettre à jour les types, puis redémarrer (`GameServer.updateCacheConfigs`). Ne pas lancer le serveur ou ces tâches dans un contexte où le cache doit rester immuable sans autorisation.

## Plugins et scripts Kotlin

- Les modules héritent de `PluginModule` (`engine/plugin/src/main/kotlin/org/rsmod/plugin/module/PluginModule.kt`) et déclarent des bindings Guice. Ils peuvent contribuer des implémentations à des bindings de type `Set`.
- `PluginModuleLoader` (`server/shared/src/main/kotlin/org/rsmod/server/shared/loader/PluginModuleLoader.kt`) utilise ClassGraph pour trouver les sous-classes directes de `PluginModule` dans les packages autorisés.
- `PluginConstants.searchPackages` (`server/shared/src/main/kotlin/org/rsmod/server/shared/PluginConstants.kt`) définit les racines `org.rsmod.api` et `org.rsmod.content`.
- Les scripts héritent de `PluginScript` et implémentent `ScriptContext.startup()` (`engine/plugin/src/main/kotlin/org/rsmod/plugin/scripts/PluginScript.kt`). `PluginScriptLoader` les découvre, les construit via l’injecteur Guice, et `GameServer.loadScripts()` exécute leur `startup()`.
- Un script déclare habituellement ses dépendances dans son constructeur injecté, puis inscrit les handlers dans `startup()`. Une fonctionnalité ne sera présente à l’exécution que si le module correspondant est compilé et découvert.

## Événements et interactions

`engine/events/src/main/kotlin/org/rsmod/events/EventBus.kt` prend en charge les événements non liés, les événements indexés par identifiant et les événements suspendus avec un récepteur. Les maps sous-jacentes résident dans `EventMap.kt` et les modules partagés fournissent un bus commun.

`api/script/src/main/kotlin/org/rsmod/api/script/ScriptEventExtensions.kt` fournit les fonctions de base (`onEvent`, `onProtectedEvent`, `onNpcAccessEvent`, `onConAccessEvent`). Les extensions spécifiques, comme `NpcScriptEventExtensions.kt`, `HeldScriptEventExtensions.kt` et les fichiers d’interfaces, donnent des API typées telles que `onOpNpc1(...)`, `onOpHeld1(...)` ou `onIfOverlayButton(...)`.

Les clics du client arrivent via les handlers réseau de `api/net/src/main/kotlin/org/rsmod/api/net/rsprot/handlers`. Le processeur d’interaction du joueur traite le routage et choisit entre handler scripté, action moteur et message de repli (`api/game-process/src/main/kotlin/org/rsmod/api/game/process/player/PlayerInteractionProcessor.kt`). Il faut vérifier quel type d’événement et quel numéro d’option conviennent à l’action visée.

### NPC

Les entités et listes de joueurs/NPC sont dans `engine/game`; les opérations, accès et événements NPC sont exposés par `api/npc` et `api/player`. `NpcInteractions` (`api/player/src/main/kotlin/org/rsmod/api/player/interact/NpcInteractions.kt`) recherche un handler compatible avec l’opération, notamment par type NPC ou groupe de contenu, puis par handlers unimplemented/default. Les scripts NPC peuvent utiliser `onOpNpc1(npcType)` ou `onOpNpc1(contentGroup)`.

Le cycle du jeu traite les phases NPC et joueurs via `api/game-process/src/main/kotlin/org/rsmod/api/game/process/GameCycle.kt` et les processeurs de `api/game-process/.../npc` et `.../player`. Des modules de contenu déclarent aussi les spawns, par exemple sous `content/areas/city/lumbridge/.../map`.

### Inventaire, objets et interfaces

`api/inv-plugin/src/main/kotlin/org/rsmod/api/inv/HeldOpScript.kt` relie les clics d’objets dans l’inventaire aux opérations de `HeldInteractions` (`api/player/src/main/kotlin/org/rsmod/api/player/interact/HeldInteractions.kt`). Ce dernier exécute le handler de type ou de groupe de contenu lorsqu’il existe; autrement, il applique des comportements moteur tels que l’équipement ou affiche le message générique prévu.

Les transactions communes sont dans `api/invtx/src/main/kotlin/org/rsmod/api/invtx/InvTransactionExtensions.kt`: `invAdd`, `invDel`, `invTransfer` et des opérations associées. Pour une interaction objet-sur-objet, l’extension d’événement `onOpHeldU` se trouve dans `api/script/.../HeldScriptEventExtensions.kt`.

Les interfaces sont également pilotées par événements. Par exemple, `content/interfaces/bank/.../BankOpenScript.kt` prépare l’ouverture/fermeture de la banque, tandis que `BankInvScript.kt` gère boutons, dépôts, retraits et déplacements. Le module `content/interfaces/prayer-tab` contient les interactions et le drain de prière.

## Combat

Les scripts de branchement sont dans `api/combat/combat-scripts` :

- `PvNCombatScript.kt` relie les opérations par défaut d’attaque NPC et les clics de sorts au service `PvNCombat`.
- `PvPCombatScript.kt` fait de même pour les joueurs et `PvPCombat`.
- `NvPCombatScript.kt` gère la riposte des NPC.

Les implémentations de combat et gestionnaires partagés se trouvent dans `api/combat/combat-scripts`, `api/combat/combat-manager`, les modules d’accuracy/max-hit et `api/spells`. Il existe des formules et des tests unitaires/intégration, mais leur présence ne certifie pas tous les scénarios en jeu. Des TODO de règles PvP/multiway et de hooks restent visibles; vérifier l’implémentation concernée avant d’étendre le combat.

## Compétences, XP et actions répétées

Le dépôt sépare les utilitaires transversaux des scripts de compétence. `Player.statAdvance(...)` est défini dans `api/player/src/main/kotlin/org/rsmod/api/player/stat/PlayerStatExtensions.kt`; les modifiers d’XP résident dans `api/stats/xpmod`. `ProtectedAccess` expose notamment `anim`, `mes`, `spam`, `delay`, `queue` et `strongQueue` (`api/player/src/main/kotlin/org/rsmod/api/player/protect/ProtectedAccess.kt`).

`content/skills/woodcutting/src/main/kotlin/org/rsmod/content/skills/woodcutting/scripts/Woodcutting.kt` est un exemple de boucle concrète : handlers d’interaction loc, contrôles d’outil/niveau/espace, délais et animations, calcul de réussite, ajout d’objets et XP. Le module a des tests d’intégration; le script mentionne encore les nids d’oiseau et effets/charges de hache comme TODO. Ne pas déduire qu’une compétence est codée à partir des seuls types de cache, références, tutoriels ou noms de répertoires.

## Cache OSRS

`server/shared/src/main/kotlin/org/rsmod/server/shared/module/CacheStoreModule.kt` fournit les stores/caches OpenRS2 et les chemins sous `.data/cache` (`vanilla`, `game`, `js5`, `enriched`). `api/cache/src/main/kotlin/org/rsmod/api/cache/CacheModule.kt` expose les types décodés par `TypeListMapDecoder`.

Au démarrage, `GameServer` charge les types puis la carte (`GameMapDecoder`), charge les références/builders/editors et exécute `TypeVerifier`. Les éditeurs et builders de contenu peuvent enrichir les configurations du cache au cours du traitement, ce qui explique pourquoi il ne faut pas démarrer le serveur ou packer le cache lorsque des modifications du cache sont interdites.

## Persistance des joueurs

La configuration par défaut de la base est SQLite (`api/db/src/main/kotlin/org/rsmod/api/db/DatabaseConfig.kt`) et cible `.data/saves/game.db`. `SqliteService` exécute les migrations et ouvre la connexion. `AccountManager` délègue le chargement et la sauvegarde aux services dédiés dans `api/account`.

Les données de compte/position/varps sont traitées par `CharacterAccountRepository`; les données modulaires passent par `CharacterDataStage.Pipeline`. Exemples actuels :

- `CharacterInventoryPipeline` charge et sauvegarde les inventaires dont le scope est `InvScope.Perm`.
- `CharacterStatPipeline` charge et sauvegarde niveaux et XP.

Ajouter un état durable suppose de définir comment il est chargé, appliqué au joueur et sauvegardé, puis d’enregistrer le pipeline correspondant. Un état en mémoire ou associé à un scope temporaire ne devient pas automatiquement persistant.

## Ajouter une fonctionnalité

1. Rechercher un module, un événement, un service et un exemple de contenu comparables; lire les définitions et signatures réelles.
2. Ajouter le script au module `content` adapté. Injecter ses dépendances, inscrire ses événements dans `ScriptContext.startup()` et s’appuyer sur les refs/types et les transactions existants.
3. Réutiliser `invAdd`/`invDel`, `statAdvance`, `ProtectedAccess` (messages, animations, délais) et les mécanismes de queue/timer selon le besoin.
4. Pour une action répétée, prendre en compte les délais, l’annulation de l’interaction, l’espace d’inventaire et l’état du monde; s’inspirer de `Woodcutting.kt`.
5. Pour les données à conserver après déconnexion, ajouter un pipeline à la persistance plutôt que de supposer qu’un varp ou inventaire quelconque est permanent.
6. Ajouter des tests de module ciblés, compiler les projets touchés, puis vérifier en jeu séparément. Compilation et tests de logique ne remplacent pas la validation client/serveur réelle.

Références plus détaillées à l’état actuel des systèmes : [`FEATURE_STATUS.md`](FEATURE_STATUS.md).
