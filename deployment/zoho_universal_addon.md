# Zoho Assist Universal Add-On incluido

El APK de Zoho Assist Universal Add-On se extrajo del paquete instalado desde
Google Play en un dispositivo conectado por USB. Se verificó el APK base con
`apksigner`; la identidad del firmante informa `CN=Zoho Corporation`.

- Paquete: `com.zoho.remoteplugin.universal`
- Versión: `1.0.9` (versionCode `12`)
- Android mínimo: 7.0 (API 24)
- Certificado SHA-256: `a9d6d0a2afdb15849b8cd31d51fe73b8e1b170baa570c2f8f2a3f8652829cbbd`
- APK base SHA-256: `269bd6b1cde8030e61c894d388a2835de601581ab67041ad24cd06e4c9ca1e4c`
- Split español SHA-256: `7255d40301380bcf5d0299ce60816722b39221a162b46ff28bb503ac3c363345`
- Split xxhdpi SHA-256: `b7b700fdf5b703f27c7f7f07a0e2a2dd0534e6db63aa6523fe6f370e2f23c69fe2`

Los tres APK se incluyen como assets y se instalan en una sesión PackageInstaller.
Android pide confirmación cuando Zoho TPV Manager no es Device Owner. Tras instalar,
el usuario debe habilitar el servicio de Accesibilidad del complemento en Ajustes.
