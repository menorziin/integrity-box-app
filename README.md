# Integrity Box App

Atalho na gaveta de apps para a WebUI do módulo [Integrity Box](https://github.com/MeowDump/Integrity-Box), sem precisar abrir o KernelSU.

O app é um WebView que carrega `/data/adb/modules/integrity-box/webroot` via root e expõe o objeto `window.ksu` com a mesma API do gerenciador do KernelSU (`exec`, `spawn`, `toast`, `fullScreen`, `moduleInfo`, `listPackages`, `getPackagesInfo`, ícones `ksu://icon/`).

## Uso

1. Instale o APK gerado pelo GitHub Actions (aba Actions → artefato).
2. No KernelSU, em **Superusuário**, libere o app **Integrity Box**.
3. Abra o app pela gaveta.
