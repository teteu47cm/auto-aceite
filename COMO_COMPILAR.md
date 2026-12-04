# Como compilar e instalar o AutoAceite

## Pré-requisitos
- Android Studio Hedgehog (2023.1.1) ou superior
- JDK 17
- SDK Android API 34

## Passos

### 1. Abrir no Android Studio
```
File → Open → selecionar pasta AutoAceiteApp/
```

### 2. Sincronizar Gradle
Clique em "Sync Now" no banner que aparecer, ou:
```
File → Sync Project with Gradle Files
```

### 3. Conectar o dispositivo
- Ativar "Opções do desenvolvedor" no Android (Settings → About → tap Build Number 7x)
- Ativar "USB Debugging"
- Conectar via USB

### 4. Compilar e instalar
```
Run → Run 'app'    (ou Shift+F10)
```

Ou via linha de comando:
```bash
./gradlew installDebug
```

## Configuração pós-instalação

### 1. Ativar o Serviço de Acessibilidade
Ao abrir o app, toque em **"⚙ Configurar Serviço de Acessibilidade"** → 
encontre **"AutoAceite — Filtro de Corridas"** e ative.

### 2. Configurar filtros
- Ative os filtros desejados com os switches
- Configure os valores de cada filtro
- Configure o custo do veículo (combustível R$/L e consumo km/L)

### 3. Ativar o auto-aceite
- Ligue o switch principal no topo
- O status mudará para **● MONITORANDO**

### 4. Abrir o Uber Driver
Com o AutoAceite monitorando, abra o Uber Driver e fique online.
Quando uma corrida chegar, o app avalia os filtros automaticamente.

## Permissões necessárias
- **Acessibilidade**: leitura da tela do Uber Driver (sem servidor)
- **Vibrar**: feedback tátil ao aceitar/rejeitar
- Nenhuma permissão de internet é necessária (100% local)

## Arquitetura

```
OfferAccessibilityService
    ↓ detecta oferta via accessibility tree
OfferParser
    ↓ extrai valor, km, duração, nota
FilterEngine
    ↓ avalia todos os filtros ativos
    ↓ ACEITAR / REJEITAR / MANUAL
Clique no botão via accessibility ACTION_CLICK
    ↓ ou swipe se botão não encontrado
Prefs (local) → salva histórico JSON
```
