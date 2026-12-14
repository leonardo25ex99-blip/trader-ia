# Trader IA

App Android (Kotlin + Jetpack Compose) que controla tu cuenta Spot de Binance por la **API oficial**, con un asistente de IA (Claude).

## Qué hace

| Pestaña | Funciones |
|---|---|
| **Inicio** | Precios en vivo, tus saldos, compra/venta rápida a mercado, órdenes abiertas y cancelarlas |
| **Chat IA** | Le escribes en español ("compra 15 USDT de ETH", "analiza BTC en 4h", "avísame si SOL baja de 150") y usa tu cuenta. **Toda compra, venta o cancelación te pide confirmación.** |
| **Alertas** | Alertas de precio con notificación (se revisan cada ~15 min en segundo plano) |
| **Bot** | Bot automático con 3 estrategias: cruce de medias (SMA), compra periódica (DCA) o decisión de la IA. Límite de USDT por operación y de operaciones por día |
| **Ajustes** | Llaves de Binance y de IA (guardadas cifradas), modo Testnet / Real, pares a seguir |

Arranca en **TESTNET** (dinero de prueba). Pasar a dinero real pide confirmación y apaga el bot.

## Compilar el APK (GitHub Actions)

1. Sube todo este contenido a un repo de GitHub (incluida la carpeta oculta `.github`).
2. Ve a **Actions → Compilar APK**. Se ejecuta solo con cada push a `main` (o con "Run workflow").
3. Al terminar, descarga el artefacto **TraderIA-apk** → `app-debug.apk` e instálalo.

## Llaves

- **Pruebas:** https://testnet.binance.vision → inicia sesión con GitHub → "Generate HMAC_SHA256 Key".
- **Real:** Binance → Perfil → Gestión de API → Crear API. Activa solo lectura y trading Spot. **Nunca actives retiros.**
- **IA:** https://console.anthropic.com → API Keys (se cobra por uso).

## Notas

- El trabajo en segundo plano lo maneja Android: cada ~15 min como mínimo, y puede retrasarse si el teléfono ahorra batería. Para que el bot no se pause, quita la optimización de batería de la app.
- No es asesoría financiera. Ninguna estrategia garantiza ganancias.
