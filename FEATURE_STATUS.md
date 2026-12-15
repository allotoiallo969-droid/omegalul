# Inventaire des fonctionnalités OSRS

## Comment lire les statuts

Les statuts distinguent les déclarations et implémentations du dépôt des essais réels en jeu. Les résultats confirmés par l’utilisateur sont indiqués comme tels; les autres évaluations proviennent d’une inspection du code et ne sont pas une certification de fonctionnement runtime.

### Fonctionnel et testé en jeu

| Fonctionnalité | Vérification utilisateur |
|---|---|
| Connexion client | Connexion confirmée avec RuneLite et le client OSRS Native. |
| Combat PvM contre NPC | Combat contre des NPC confirmé. Cela ne valide pas toutes les mécaniques de combat. |
| Drops à la mort d’un NPC | Des drops ont été confirmés en jeu; voir la limite sur les tables de loot ci-dessous. |
| Banque | Fonctionnement confirmé en jeu. |

### Implémenté mais non testé

| Fonctionnalité | Éléments du dépôt | Limites |
|---|---|---|
| Transactions d’inventaire | `api/invtx/.../InvTransactionExtensions.kt`: ajout, retrait, transfert et transactions; tests unitaires/intégration présents. | Pas de confirmation directe en jeu fournie pour tous les comportements. |
| Équipement de base | `api/player/.../HeldEquipOp.kt`, `WornUnequipOp.kt`, `HeldInteractions.kt`; tests d’intégration d’équipement dans `api/player`. | Les cas personnalisés et toutes les interactions d’objets ne sont pas validés. |
| Interface et actions de banque | `content/interfaces/bank/.../BankOpenScript.kt` et `BankInvScript.kt`; tests d’intégration et nombreux tests de quirks. | Le fonctionnement général est aussi confirmé par l’utilisateur; cette ligne décrit l’implémentation du dépôt, pas une couverture exhaustive de tous les cas en jeu. |
| Prayer (interface, activation et drain) | `content/interfaces/prayer-tab/.../PrayerTabScript.kt`, `PrayerDrainScript.kt`, `QuickPrayerScript.kt` et `PrayerRepository.kt`. | Présence de logique concrète, mais pas de test en jeu confirmé. Ne couvre pas automatiquement l’action « Bury Bones ». |
| Woodcutting | `content/skills/woodcutting/.../Woodcutting.kt`: coupe, niveaux, haches, XP, logs, animations, délais et respawn; tests d’intégration présents. | Nids d’oiseau et effets/charges de hache sont des TODO dans le script; boosts Woodcutting également incomplets dans `WoodcuttingLevelBoosts.kt`. |
| Transport en canoë | `content/travel/canoe/.../scripts` contient station, mise à l’eau, façonnage et trajet. | Implémentation de contenu présente; fonctionnement réel non confirmé par l’utilisateur. |
| Sorts de combat élémentaires | `content/skills/magic/spell-attacks/.../ElementalSpells.kt` enregistre des attaques; combat magique raccordé par `PvNCombatScript`/`PvPCombatScript`. | Couverture des autres sorts/effets utilitaires et fonctionnement en jeu non confirmés. |

### Partiellement implémenté

| Fonctionnalité | Éléments du dépôt | Limites |
|---|---|---|
| Combat PvM | `api/combat/combat-scripts/.../PvNCombatScript.kt`, `PvNCombat.kt`, calculs d’accuracy/max-hit et gestion des NPC. Combat testé par l’utilisateur. | Des TODO restent dans les validations/hooks et règles multiway/singles; ne pas généraliser le test confirmé à tous les styles ou NPC. |
| Combat PvP | `PvPCombatScript.kt`, `PvPCombat.kt`, formules et tests de formules PvP. | Aucun test en jeu confirmé; TODO de règles multiway/singles-plus visibles. |
| Drops et loot | `api/death/.../NpcDeath.kt` gère les morts et ajoute actuellement des bones au sol sur le chemin `deathWithDrops`; le dépôt d’objets existe via les repositories. | Le code contient explicitement `TODO: Drop tables`. Le test utilisateur confirme des drops observés, mais une table générale par NPC n’est pas implémentée dans ce point de mort. Les NPC avec queue de mort personnalisée doivent appeler explicitement la gestion appropriée. |
| Magic | Registre dans `api/spells`; sorts de combat raccordés aux interactions et attaques élémentaires dans le contenu. Plusieurs définitions de sorts et destinations existent dans `SpellObjs.kt`. | Une donnée de sort ou un registre ne prouve pas l’exécution de son effet. Les sorts utilitaires et téléportations magiques ne sont pas confirmés. |
| Ranged | Les chemins PvM/PvP utilisent styles et types d’attaque; formules, munitions et quelques armes/attaques spéciales sont présentes. | Fonctionnement en jeu non confirmé; cela ne signifie pas que toutes les armes, munitions et effets sont complets. |
| Téléportation / transport | Le système de canoës est présent; les définitions `api/spells/.../SpellObjs.kt` renseignent des destinations pour des sorts. | La recherche de l’utilisation de `spell_telecoord` n’a pas identifié le chemin d’exécution correspondant. Seules les métadonnées de téléportation magique ne suffisent pas à confirmer son fonctionnement. |

### Absent

| Fonctionnalité | Indice constaté |
|---|---|
| Pickpocket / Thieving | Aucun script de pickpocket ou boucle de Thieving n’a été trouvé dans le code Kotlin inspecté. L’utilisateur confirme que pickpocket affiche « Nothing interesting happens ». `NpcInteractions` et le processeur joueur disposent de comportements de repli quand aucun handler ne correspond. |
| Bury Bones | Aucun handler d’interaction d’objet pour bury bones n’a été trouvé. L’utilisateur confirme que l’action ne fonctionne pas. `HeldInteractions.opHeld1` émet `constants.dm_default` sans handler; cette constante correspond au message générique « Nothing interesting happens. ». La présence de bones dans les drops ne fournit pas leur action d’enterrement. |
| Mining | Aucun script de minage/boucle de compétence n’a été identifié dans le contenu Kotlin inspecté. Les dialogues/références de compétence ne constituent pas une implémentation. |
| Fishing | Le sous-projet `content/skills/fishing` existe, mais aucun fichier Kotlin de contenu `src/main` n’a été trouvé lors de l’inspection. |
| Cooking | Le sous-projet `content/skills/cooking` existe, mais aucun fichier Kotlin de contenu `src/main` n’a été trouvé lors de l’inspection. |
| Smithing | Des dialogues de tutoriels évoquent Smithing; aucune boucle de forge n’a été trouvée dans le contenu inspecté. |
| Crafting | Des références de guide d’interface existent; aucune implémentation de fabrication n’a été identifiée dans le contenu inspecté. |
| Quêtes jouables | Des dialogues mentionnent des quêtes et consultent certaines varps, mais aucune chaîne de quête jouable n’a été identifiée dans les sources examinées. |

### À vérifier

| Fonctionnalité ou question | Pourquoi une vérification reste nécessaire |
|---|---|
| Combat PvP en jeu | Les handlers et services existent, mais aucun essai réel de l’utilisateur n’a été rapporté et des TODO de règles de combat restent visibles. |
| Combat magic/ranged en jeu | Le code a des chemins concrets, mais aucune validation en jeu n’a été fournie pour les différentes attaques. |
| Téléportation par sorts | `SpellObjs.kt` associe des XP/destinations aux sorts; aucun consommateur de `spell_telecoord` n’a été retrouvé pendant la recherche ciblée. Tester l’action réelle serait nécessaire avant de déclarer cette fonctionnalité opérationnelle. |
| Origine/variété des drops confirmés | L’utilisateur a vu des drops, alors que le chemin générique `NpcDeath.spawnDeathDrops` ajoute les bones et indique que les drop tables restent à faire. Il faut établir en jeu quels NPC et objets sont concernés avant de conclure à l’existence de tables de loot. |
| Tests complets des fonctionnalités « Implémenté mais non testé » | Tests du dépôt, compilation ou présence de handlers ne remplacent pas un test avec le client. Les fonctionnalités listées n’ont pas été lancées/testées dans le cadre de cette documentation. |

## Références principales

Les chemins sont relatifs à la racine du dépôt.

- Démarrage, chargement de cache et scripts : `server/app/src/main/kotlin/org/rsmod/server/app/GameServer.kt`
- Découverte de modules et de scripts : `server/shared/src/main/kotlin/org/rsmod/server/shared/loader/PluginModuleLoader.kt`, `PluginScriptLoader.kt`
- Événements : `engine/events/src/main/kotlin/org/rsmod/events/EventBus.kt`; extensions scripts dans `api/script/src/main/kotlin/org/rsmod/api/script`
- NPC et interactions par défaut : `api/player/src/main/kotlin/org/rsmod/api/player/interact/NpcInteractions.kt`
- Clics d’objets d’inventaire et repli : `api/inv-plugin/src/main/kotlin/org/rsmod/api/inv/HeldOpScript.kt`, `api/player/src/main/kotlin/org/rsmod/api/player/interact/HeldInteractions.kt`
- Transactions d’inventaire : `api/invtx/src/main/kotlin/org/rsmod/api/invtx/InvTransactionExtensions.kt`
- XP : `api/player/src/main/kotlin/org/rsmod/api/player/stat/PlayerStatExtensions.kt`
- Combat : `api/combat/combat-scripts/src/main/kotlin/org/rsmod/api/combat/scripts/PvNCombatScript.kt`, `PvPCombatScript.kt`
- Mort et drops NPC : `api/death/src/main/kotlin/org/rsmod/api/death/NpcDeath.kt`
- Banque : `content/interfaces/bank/src/main/kotlin/org/rsmod/content/interfaces/bank/scripts/BankOpenScript.kt`, `BankInvScript.kt`
- Prayer : `content/interfaces/prayer-tab/src/main/kotlin/org/rsmod/content/interfaces/prayer/tab/scripts/PrayerTabScript.kt`, `PrayerDrainScript.kt`
- Woodcutting : `content/skills/woodcutting/src/main/kotlin/org/rsmod/content/skills/woodcutting/scripts/Woodcutting.kt`
- Sorts/destinations : `api/spells/src/main/kotlin/org/rsmod/api/spells/configs/SpellObjs.kt`
- Persistance : `api/account/src/main/kotlin/org/rsmod/api/account/character/main/CharacterAccountRepository.kt`, `inv/CharacterInventoryPipeline.kt`, `stats/CharacterStatPipeline.kt`
