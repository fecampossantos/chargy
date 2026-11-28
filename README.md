# Chargy 👀⚡

Um pet virtual minimalista e **super expressivo** feito para telas AMOLED redondas do **Samsung Galaxy Watch (Wear OS)**.

Quando o relógio encosta na base magnética de carregamento, o **Chargy** desperta automaticamente sobre a tela padrão da One UI Watch: apenas dois olhos luminosos cheios de vida que respondem a **carinho**, **toques**, **voz/perguntas** e **movimentos físicos do relógio** com física de molas a 60 fps e síntese vocal em tempo real (*humming* por formantes — 100% offline).

---

## Download Rápido (APK pré-compilado)

O repositório já inclui o APK assinado pronto para sideload na raiz do projeto:
- **[`chargy-watch.apk`](./chargy-watch.apk)** (~850 KB, Wear OS / Android 8.0+)

---

## Funcionalidades & Interações

### 1. Carregamento Automático no Galaxy Watch
- **Auto-despertar ("Mm-Oiii~!!")**: Detecta `ACTION_POWER_CONNECTED` via serviço leve em segundo plano, acorda a tela sobrepondo o anel rápido de carregamento da Samsung e dá um *"Oiii~!"* alegre abrindo os olhos.
- **Bateria em 100%**: Ao completar a carga, os olhos mudam para verde-menta brilhante, dançam e cantam uma fanfarra comemorativa.
- **Modo Cochilo & Proteção AMOLED**:
  - Fundo `#000000` puro (zero consumo nos pixels pretos) + **órbita sutil anti-*burn-in*** (deslocamento imperceptível em curva de Lissajous).
  - Após ~28s sem interação carregando, solta um suspiro e entra em **modo soneca** com pálpebras pesadas respirando devagar e brilho reduzido para manter o relógio frio — acordando instantaneamente ao ouvir sua voz ou sentir um toque.
- **Despedida ("Tcha-aaau~!")**: Tanto ao **tirar do carregador** quanto ao fechar pelo **botão Voltar**, ele abana os olhos dando tchauzinho e faz um som característico de despedida antes de fechar.

### 2. Toques & Carinho na Tela (`Theme` sem *swipe-to-dismiss*)
- **Carinho contínuo**: Deslize o dedo suavemente de um lado para o outro na tela — os olhos se inclinam acompanhando seu dedo, derretem em arcos felizes (`◠ ◠`) em tom água-marinha quente, ronronam com *humming* melódico + micro-vibração tátil e soltam um suspiro carinhoso ao terminar.
- **Toque simples fora dos olhos**: Olhar rápido e curioso (*saccade*) para o ponto tocado + *"hm?"* / *"oi?"* (6 variações).
- **Cutucão direto no olho esquerdo ou direito**: Piscada rápida e surpresa só naquele olho (*"ui!"*, *"epa!"*, *"ai!"* com timbres distintos para cada lado).
- **4+ cutucões seguidos**: Fica bravinho de brincadeira (`\ /`, brilho coral-âmbar e protesto resmungado *"hm-hmph!"*).
- **Toque duplo**: Pulos elásticos de alegria com risadinhas/melodias variadas.
- **Segurar o dedo na tela**: Foca fascinado no seu dedo (ficando levemente vesgo se segurar no meio!) com *"oooooh~?"*.

### 3. Voz & Detecção de Perguntas (100% Offline)
- Enquanto você fala, os olhos ficam atentos (um olho levemente mais aberto e cabeça inclinada) pulsando junto com o volume da sua voz.
- **Perguntas** (subida de frequência fundamental `f0` no final da frase detectada via autocorrelação): Faz expressão inquisitiva (`🤨`) pensando e responde com entonações variadas de dúvida/confirmação (*"Hmmmm... ah-hã!"*, *"Uééé~? mm-hm!"*, etc.).
- **Fala empolgada vs. conversa calma**: Responde no mesmo ritmo silábico e nível de energia, com **bloqueio automático contra eco** do próprio alto-falante do relógio.

### 4. Sensores Físicos de Movimento (Acelerômetro & Giroscópio)
- **Peso e Inércia Contínua**: Ao inclinar o pulso, os olhos acompanham sutilmente a gravidade como se tivessem peso real dentro do vidro.
- **Chacoalhar o relógio → Enjoado**: Os olhos ficam **verde-enjoo**, giram em órbitas circulares opostas trocando de tamanho, entortam as pálpebras e soltam um som tonto (*"uuu-waaa-bleeegh~"*) seguido de uma chacoalhada de recuperação.
- **Balançar devagar → Ninar**: Embalar o relógio suavemente de um lado para o outro deixa os olhos em tom lilás calmo, pesando as pálpebras progressivamente enquanto cantarola melodias suaves de ninar até pegar no sono!
- **Giro rápido & Ponta-cabeça**: Faz *"wheeee~!"* em giros rápidos de pulso e fica surpreso (*"uôôô-ué?!"*) quando segurado de cabeça para baixo.

---

## Como Instalar no Samsung Galaxy Watch (Sideload via Wi-Fi ADB)

Os relógios Galaxy Watch (Wear OS) instalam APKs via **Depuração Sem Fio**:

### Passo 1 — Parear e conectar o relógio no Wi-Fi
1. No Galaxy Watch, abra **Configurações → Sobre o relógio → Informações do software** e toque **7 vezes** em **Versão de Software** até ativar as *Opções do desenvolvedor*.
2. Volte em **Configurações → Opções do desenvolvedor**, ative **Depuração ADB** e entre em **Depuração sem fio** (na mesma rede Wi-Fi do PC).
3. Toque em **Parear novo dispositivo** e rode no terminal:
   ```bash
   adb pair IP_DO_RELOGIO:PORTA_DE_PAREAMENTO
   ```
   *(Digite o código de 6 dígitos exibido no relógio).*
4. Caso o relógio não apareça automaticamente em `adb devices -l`, conecte na porta principal exibida na tela *Depuração sem fio*:
   ```bash
   adb connect IP_DO_RELOGIO:PORTA_PRINCIPAL
   ```

### Passo 2 — Rodar o instalador automático

**No Windows (CMD / PowerShell):**
```bat
install_watch.bat
```

**No Linux / WSL / macOS:**
```bash
./install_watch.sh
```

Os scripts instalam o [`chargy-watch.apk`](./chargy-watch.apk) já concedendo automaticamente:
- Permissão de microfone e notificações (`adb install -r -g`)
- Sobreposição de tela para despertar sozinho sobre a tela de carga (`SYSTEM_ALERT_WINDOW`)
- Exceção de otimização de bateria para o monitor de carregamento (`deviceidle whitelist`)

<details>
<summary><b>Comandos ADB manuais (opcional)</b></summary>

```bash
adb install -r -g chargy-watch.apk
adb shell appops set com.chargy.pet SYSTEM_ALERT_WINDOW allow
adb shell cmd deviceidle whitelist +com.chargy.pet
adb shell am start -n com.chargy.pet/.PetActivity
```
</details>

---

## Arquitetura do Projeto

```text
chargy/
├── chargy-watch.apk                 # APK pré-compilado pronto para sideload
├── install_watch.bat                # Instalador ADB automático (Windows)
├── install_watch.sh                 # Instalador ADB automático (Linux/macOS/WSL)
└── app/src/main/
    ├── AndroidManifest.xml          # Permissões Wear OS, serviço specialUse e receivers
    └── java/com/chargy/pet/
        ├── PetActivity.kt           # Activity fullscreen AMOLED, ciclo de carga e sensores
        ├── ChargingWatcherService.kt# Monitor dinâmico de conexão/desconexão magnética
        ├── BootReceiver.kt          # Inicialização automática pós-boot / update
        ├── ChargingDreamService.kt  # Screensaver opcional (Android DreamService)
        ├── audio/
        │   ├── HummingSynthesizer.kt# Sintetizador DSP 48kHz MODE_STATIC de 2 formantes vocais
        │   └── VoiceListener.kt     # VAD adaptativo + rastreador de pitch (perguntas)
        ├── sensor/
        │   └── MotionAnalyzer.kt    # Acelerômetro/giroscópio (enjoo, ninar, giro, inércia)
        └── ui/
            ├── EyeRig.kt            # Rig físico de molas amortecidas e estados emocionais
            └── PetView.kt           # Renderizador vetorial 60fps (Path.Op.DIFFERENCE) + gestos
```

---

## Como Compilar do Código-Fonte

Requisitos: **JDK 17+** e **Android SDK (API 35)**.

```bash
./gradlew assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk chargy-watch.apk
```
