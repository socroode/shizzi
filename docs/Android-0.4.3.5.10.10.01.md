# Shizzi HOTSPOT Android 0.4.3.5.10.10.01

Version de test ARM64, Android 11 ou ultérieur, code 49. Base Android 0.4.3.5.10.10, code 48, commit 433ff7201b0dd37c7afaf5acff7d46c4347878aa. Seul le routeur change. Les applications intégrées conservent leurs versions et signatures de la .10. Cette version ne synchronise pas de routeurs.

## Préparer le routeur d’essai

1. Sur le téléphone d’essai, arrêter le partage de la .10. Dans Hotspot → Admin, exporter la sauvegarde protégée par un mot de passe d’au moins 12 caractères. Conserver le fichier .shizzi, le mot de passe séparément et l’APK .10.
2. Installer uniquement Shizzi-app-0.4.3.5.10.10.01.apk sur ce téléphone. Pour une mise à jour signée, conserver l’installation et ses données. Si Android refuse la mise à jour, arrêter et vérifier la signature avant toute autre manipulation.
3. Comparer comptes, quotas, dates, codes dédiés, historique, accès Media, messagerie et portail personnalisé avec la .10. Le crédit est désactivé par défaut, les anciens prix sont en XPF. Utiliser des comptes et des coupons d’essai.
4. Lancer le partage puis relier une tablette au Wi-Fi du routeur. Ouvrir le portail dans Shizzi+ ou dans le navigateur. L’administration Web se trouve sur https://192.0.2.1/admin lorsque l’administration distante est activée. Vérifier le certificat avec l’empreinte du routeur. La gestion du crédit se fait sur le routeur et dans l’administration Web.

## Configurer les ventes

- Ouvrir Crédit dans Hotspot ou Crédit prépayé dans l’administration Web. Activer les achats puis enregistrer. Sélectionner une seule devise pour l’installation parmi XPF, XOF, EUR, USD, CNY ou saisir un autre code. Le symbole est personnalisable, la précision va de 0 à 6 décimales. Le point et la virgule sont acceptés. Les valeurs non représentables sont refusées sans arrondi.
- Vérifier le catalogue avant activation. Tout prix strictement positif rend l’offre achetable avec du crédit. Une offre au prix zéro reste accessible par code dédié. Les pass Media sont proposés lorsque le service Media est activé. Une prolongation nécessite un volume Data restant avec une date de validité.
- Dans Vouchers ou dans les éditeurs Web, créer ou modifier les offres Internet et Media. La valeur de 30 jours correspond à 43 200 minutes dans l’éditeur Web. Choisir un identifiant distinct par offre. Les prix et les droits proviennent du routeur.
- Dans Crédit, saisir le montant et le nombre de coupons (1 à 100 par lot). Conserver les codes à l’abri. Les coupons non utilisés peuvent être désactivés. Contrôler les mouvements de crédit par compte.
- Changer de devise ou de précision remet les tarifs du catalogue à zéro après confirmation. L’opération est bloquée en présence d’un solde non nul ou de coupons monétaires actifs non utilisés. Aucun change automatique. Désactiver les achats conserve les soldes. Un compte créditeur ne peut pas être supprimé.

## Portail et essai

Le champ habituel accepte les codes Internet, Media ou crédit. Un code monétaire ajoute au solde sans activer un forfait. Le client choisit une offre, ouvre « Acheter avec mon crédit », vérifie le solde restant et confirme. Le routeur revalide l’offre et le solde avant d’enregistrer ensemble l’achat, le débit et les droits. Les codes dédiés gardent leur fonctionnement.

Un modèle avec {{CONTENT}} affiche les offres après connexion. Pour positionner le catalogue et le montrer avant connexion, insérer {{OFFRES}} une seule fois dans le HTML, hors d’un formulaire, en conservant {{CONTENT}} pour le compte. Les anciennes cartes de prix écrites à la main restent statiques. Les retirer du modèle si elles font doublon. Les principaux libellés du nouveau bloc incluent le chinois simplifié sur les modèles avec zh-Hans ou shizzi-zh.

1. Créditer 12,50 et acheter une offre à 7,25. Attendre 5,25 de solde et une activation. Réessayer le même code, actualiser, puis relancer le téléphone. Vérifier le solde et l’historique.
2. Essayer une offre trop chère, une prolongation invalide et un coupon désactivé. Aucun débit. Modifier un prix depuis l’administration entre affichage et achat. Vérifier le refus de l’ancienne offre.
3. Confirmer deux fois et couper le Wi-Fi pendant une confirmation. Après reconnexion, vérifier le solde et le forfait avant de recommencer. Contrôler qu’un seul achat a pu être appliqué pour le même état du compte.
4. Tester un coupon Internet dédié, un pass Media dédié et une prolongation Media par crédit. Vérifier les compteurs Internet, les sessions, le portail personnalisé et les téléchargements locaux hors Internet.
5. Partage arrêté, exporter puis restaurer sur un appareil de test. Comparer soldes, mouvements, inventaire de codes, prix et droits.

## Sauvegardes

Les sauvegardes .10 de schéma 5 sont importables. Les nouveaux exports chiffrés utilisent le schéma 6 pour le crédit, les prix exacts et les reçus. La .10 ne relit pas le nouveau schéma. Conserver la sauvegarde d’origine séparément. Une restauration ancienne peut rétablir des codes déjà consommés et effacer les opérations ultérieures. Ne jamais faire circuler deux copies actives de la même base.

Aucune validation matérielle ni diffusion en version stable n’est impliquée par la compilation automatique.
