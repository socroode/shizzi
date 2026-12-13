# Shizzi HOTSPOT Android 0.4.3.5.10.10 · candidat 48

## Administration locale

Connecter le client au Wi-Fi du routeur. Dans Hotspot → Admin, activer l’administration distante avec les identifiants existants. Ouvrir https://192.0.2.1/admin dans un navigateur complet avec Web Crypto. Le port HTTP redirige vers HTTPS. Comparer le SHA-256 du certificat au code affiché sur le téléphone routeur. Le bouton d’export fournit uniquement le certificat public X.509 DER. La confiance dans ce certificat autosigné dépend du navigateur et du système. En cas d’alerte non résolue, utiliser Shizzi Admin avec vérification de l’empreinte. Ne pas désactiver les contrôles TLS.

Les commandes utilisent l’API Admin existante. Les débits des offres sont en Mbit/s et les volumes en Go décimaux. Le portail ne change que sur confirmation explicite ou lors d’une restauration complète. Un dossier média sans restriction de comptes reste visible pour tous les comptes autorisés. Autoriser d’abord les sources Android sur le routeur. Les services locaux utilisent le Wi-Fi, avec les mêmes droits de compte et de pass média qu’en 0.4.3.5.10.9. Les autres applications et contenus externes éventuellement inclus dans un HTML personnalisé restent hors du contrôle de Shizzi.

## Sauvegarde

Arrêter le partage. Dans Hotspot → Admin, choisir un mot de passe de sauvegarde unique de 12 caractères minimum, le confirmer et exporter vers un stockage local. Conserver ce mot de passe séparément. L’export relit le document pour vérifier les octets. L’import remplace aussi le mot de passe administrateur par celui de la sauvegarde. Exporter d’abord la base de destination. Importer uniquement un fichier de confiance. Vérifier ensuite le portail, les montants, les autorisations des dossiers et relancer l’indexation média. Une restauration ancienne peut rétablir des soldes déjà consommés.

## Contrat portable v1

Fichier .shizzi binaire. Octets 0–7 ASCII SHIZZI01, 8–23 sel aléatoire, 24–35 nonce aléatoire. Les 36 octets servent de données authentifiées AES-256-GCM. La suite contient le JSON UTF-8 chiffré puis le tag de 16 octets. Clé de 32 octets dérivée par PBKDF2-HMAC-SHA256, 600 000 itérations, mot de passe UTF-8 sans normalisation. Charge utile maximale de 32 Mio. Refuser tout tag invalide ou format inconnu avant écriture.

| Champ | Représentation |
| --- | --- |
| version | Entier 1 |
| database | Schéma 5 de encodeCybercafeState, avec comptes, débits, dates, crédits, compteurs, caméras, appareils, offres, vouchers et historiques Internet et média, portail HTML et vérificateurs d’authentification |
| folders | Tableau MediaFolderStore, sources Android, catégories et restrictions |
| mediaEnabled | Booléen |
| chat | Objet MessagingStore v1, groupes, messages, marqueurs de lecture et prochain identifiant, ou null sans stockage |

Utiliser des entiers 64 bits pour les compteurs et dates Unix en millisecondes. Les URI Android nécessitent une nouvelle association sur un autre système. Les vidéos et fichiers audio, l’index dérivé, les journaux techniques, les réglages propres au téléphone, les sessions, les identifiants de service et les clés privées ne sont pas transférés. Le compteur de synchronisation réseau redémarre avec le nouveau moteur. Le journal de reprise reste dans le stockage privé du routeur pendant le remplacement. Ce contrat prépare une future implémentation. Aucune exécution OpenWrt n’a été réalisée.

## Recette sur appareils avant autorisation de diffusion

1. Sur un routeur ARM64 sous Android 11 ou ultérieur, sauvegarder les données puis mettre à jour la version 47 signée sans désinstallation. Vérifier les soldes, l’identité TLS et le rendu du HTML français/chinois réel.
2. Couper les connexions Internet du routeur et les données mobiles du client. Relever les compteurs Shizzi. Ouvrir le portail, le test de débit, la messagerie, les appels, les deux téléchargements et une vidéo autorisée. Vérifier les compteurs après reconnexion. Répéter à solde nul.
3. Vérifier la connexion HTTPS et la révocation après déconnexion et rotation des identifiants. Tester la création de compte, les recharges, le débit, la caméra, le transfert média et les droits sur deux clients différents.
4. Sur un routeur de test, restaurer la sauvegarde. Comparer les historiques, crédits, messages, droits et HTML. Tester un mot de passe incorrect et un fichier tronqué. Vérifier que la base reste intacte.
5. Tester la reprise après veille, coupure Wi-Fi, redémarrage et restauration de l’accès Internet. Consigner modèles, versions, mesures et incidents avant la validation personnelle.
