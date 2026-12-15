# Zap Transcritor

Monitora a pasta de áudios do WhatsApp Business, transcreve áudios **recebidos**
(Whisper large-v3 / Groq, WAV 16 kHz mono, pedaços de 10 min) e envia a transcrição por SMS.

## Gerar o APK
1. Crie um repositório no GitHub e suba estes arquivos na branch `main`.
2. Aba **Actions → Build APK** (roda sozinho a cada push, ou use *Run workflow*).
3. Ao terminar, baixe o artefato **zap-transcritor-apk** (contém `app-debug.apk`).

## Uso
1. Instale o APK e abra o app.
2. Informe API Key, telefone (com +55 e DDD) e escolha a pasta
   `Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes`.
3. Toque em **Iniciar** e conceda SMS e notificações.
4. Em Configurações do Android, desative a otimização de bateria para o app.

Os áudios que já estavam na pasta no primeiro início são ignorados.
Subpastas chamadas "Sent" (enviados) são ignoradas.
SMS é limitado a 1000 caracteres (`MAX_SMS_CHARS` em `WatcherService.kt`).
