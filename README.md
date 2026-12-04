# AutoAceite

App **Android** que auxilia motoristas a **filtrar ofertas de corrida** com regras configuráveis, usando **AccessibilityService**, overlay flutuante e leitura de notificações.

![Android](https://img.shields.io/badge/Android-Kotlin-3DDC84?style=flat-square&logo=android)
![API](https://img.shields.io/badge/API-34+-34A853?style=flat-square)

## Pré-visualização

<p align="center">
  <img src="docs/images/painel.png" alt="Tela principal do AutoAceite" width="400"/>
</p>

## O que faz

- Monitora a tela do app de corridas via **serviço de acessibilidade**
- Extrai dados da oferta (`OfferParser` + `FilterEngine`): valor, distância, destino, etc.
- Mostra **barra/card flutuante** (overlay) com aceitar/recusar ou só alerta visual
- Filtros salvos em preferências (`Prefs` / `FilterConfig`)
- Suporte a **OCR** (`OcrReader`) quando o texto não vem limpo na árvore a11y
- Opcional: `UberNotificationListener` para eventos de notificação

## Como funciona

```text
[App de corrida em primeiro plano]
        ↓ eventos TYPE_WINDOW_CONTENT_CHANGED
[OfferAccessibilityService]
        ↓ OfferParser → OfferData
[FilterEngine] → passa / bloqueia conforme regras
        ↓
[OverlayBar / OverlayCard / FloatingBubbleService] → feedback ao motorista
```

O usuário precisa **ativar manualmente** o serviço em *Configurações → Acessibilidade* e permitir **exibir sobre outros apps**.

## Como compilar

Pré-requisitos: **Android Studio** (Hedgehog+), **JDK 17**, **SDK 34**.

```bash
git clone https://github.com/teteu47cm/auto-aceite.git
cd auto-aceite
```

Abra a pasta no Android Studio → *Sync Gradle* → *Run* no dispositivo.

Linha de comando:

```bash
./gradlew installDebug
```

Detalhes adicionais em `COMO_COMPILAR.md`.

## Estrutura

```text
app/src/main/java/com/processosofia/autoaceite/
  engine/          # OfferParser, FilterEngine
  service/         # Accessibility, overlays, OCR
  model/           # OfferData, FilterConfig
  storage/         # Prefs
```

## Aviso importante

Este projeto é **código de estudo e portfólio** em Android avançado. O uso em produção pode violar os **termos de uso** de aplicativos de mobilidade. Use apenas em ambiente controlado e de forma ética.

## Autor

**[@teteu47cm](https://github.com/teteu47cm)**

## Licença

MIT