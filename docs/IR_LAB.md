## Português (Brasil)

O **Hent IR Lab** é um APK separado para identificar o protocolo do ar Hent
12 V. Instala ao lado do controle normal. A versão 0.2.0 reúne 150 testes.
Os lotes **B–D** adicionam 125 sinais (67 testes iniciais de ligar/alternar
e 58 de desligar):

| Lote | Testes | Famílias em destaque |
| --- | ---: | --- |
| B | 47 | Carrier, Haier, Kelvinator, Whirlpool, Bosch e portáteis |
| C | 38 | LG, Samsung, Daikin, Toshiba e Panasonic |
| D | 40 | Fujitsu, Mitsubishi, Hitachi, Sharp, Sanyo e Corona |

Comece pelo lote B. Use **Pular para próximo Ligar ou Alternar** se não
houver reação. O aplicativo salva a posição e os resultados de cada lote.
**Copiar resultados** copia o lote selecionado.

O lote A traz 25 sinais candidatos
de 13 variantes: Coolix, Midea, Gree YAW1F e YBOFB, TCL112, Goodweather,
Kelon, Kelon168, Haier YRW02, Neoclima, Mirage, Trotec e Airton.

1. Com o ar desligado, aponte o emissor do celular para o receptor do ar.
2. Em um item **Ligar**, toque em **Enviar este sinal**, aguarde alguns segundos
   e registre a reação. Se o ar ligar, teste o **Desligar** da mesma família.
   Se não reagir, pule para o próximo **Ligar**. Kelon tem um único sinal
   de alternância.
3. Toque em **Copiar resultados** e cole o texto no chat. Se reagir, diga
   também o que mudou e em qual estado o ar estava antes.

A mensagem de envio só indica atividade do celular. Os sinais
são de protocolos conhecidos, sem confirmação de compatibilidade com o Hent.

## English

**Hent IR Lab** is a standalone APK that installs beside the regular remote.
Batches A–D contain 150 trials. B–D add 125 signals, including 67 initial
ON/toggle tests. Use the batch selector and skip button; copied results cover
the selected batch.
Start with the AC off and send one ON signal at a time. If it turns on,
try the matching OFF signal; otherwise skip to the next ON. Kelon has a
single toggle signal. Record the observed reaction and copy the results.

## Signal provenance / Origem dos sinais

Generated and decoded locally using [IRremoteESP8266 at
1e2f0f3](https://github.com/crankyoldgit/IRremoteESP8266/tree/1e2f0f3ef0a93cbf2a8ddb2e95130f8f4c584b3f).
The build bundles the generated timings only. IRremoteESP8266 is LGPL-2.1;
see [third-party notices](../THIRD_PARTY_NOTICES.md).
To regenerate with a checkout at that revision:

```sh
IR_SRC=../IRremoteESP8266
g++ -std=gnu++11 -DUNIT_TEST -I"$IR_SRC/src" -I"$IR_SRC/test" \
    tools/generate_lab.cpp "$IR_SRC"/src/*.cpp -o /tmp/hent-generate-lab
/tmp/hent-generate-lab > /tmp/hent-batch-a.json &&
    cp /tmp/hent-batch-a.json app/src/lab/assets/ir/batch-a.json
python3 tools/generate_lab_extended.py "$IR_SRC"
./gradlew testLabUnitTest lintLab assembleLab
```

## v0.3.0 — Busca automática / Automatic scan

- Selecione um lote e toque **Iniciar / continuar busca automática**.
  O aplicativo percorre somente Ligar/Alternar, mantendo os testes de Desligar
  disponíveis manualmente. Testa a frequência original e 30, 33, 36, 38, 40
  e 56 kHz sem duplicatas e somente dentro das faixas informadas pelo celular.
  Frequências não informadas como suportadas não são enviadas.
- Escolha 3, 5 (padrão) ou 8 segundos para observar **após** cada envio.
  Mantenha o celular apontado ao receptor. Cada lote é iniciado separadamente.
- Se o ar reagir, toque **Reagiu — parar**. A sequência e a frequência ficam
  salvas como candidatas. Use **Repetir último sinal** para confirmar.
  Um envio já iniciado não pode ser cortado; nenhuma etapa seguinte é agendada.
- **Pausar busca** e sair da tela interrompem o avanço. A posição é salva e
  só continua com um novo toque em Iniciar. **Reiniciar busca deste lote**
  volta ao começo. Um erro de transmissão interrompe a busca sem pular a etapa.
- **Copiar resultados** inclui candidatos com ID/frequência e os cinco envios
  mais recentes, úteis se a reação ocorreu com atraso. Um candidato não é uma
  compatibilidade confirmada. O telefone não recebe confirmação do ar.
- These controls are also available in English. Automatic scanning tests
  ON/toggle waveforms at the native carrier plus the six carriers above.
  Only phone-reported carrier ranges are allowed. Observation time starts
  after transmission; pause, reaction, backgrounding or failure stops scanning.
  Resume uses a saved cursor and never starts automatically on app launch.
  Results include exact candidate IDs/carriers and recent transmission history.
- The catalog is unchanged: 150 manual trials; the scan varies their carrier
  frequency, not their encoding. No original Hent waveform has been captured.
