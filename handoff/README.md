# Come far partire il test notturno sul Galaxy S21 Ultra

## Sul telefono (S21 Ultra) - una volta sola
1. Impostazioni > Info sul telefono > Informazioni software > tocca **Numero build** 7 volte (chiede il PIN):
   si sbloccano le Opzioni sviluppatore.
2. Impostazioni > Sicurezza e privacy > **Blocco automatico (Auto Blocker)**: **disattivalo**, altrimenti
   Samsung blocca i comandi via USB.
3. Impostazioni > Opzioni sviluppatore:
   - **Debug USB**: attivo
   - **Rimani attivo** (lo schermo resta acceso mentre è in carica): attivo
4. Per stanotte: Impostazioni > Schermata di blocco > Tipo di blocco schermo > **Scorrimento** (o Nessuno).
   Con PIN/impronta Claude Code non può sbloccarlo da solo. Domattina rimetti il tuo blocco.
5. Attiva **Non disturbare**, così le notifiche non finiscono negli screenshot.
6. Collega il telefono al PC col cavo USB (si ricarica anche così). Quando sul telefono compare
   "Consentire il debug USB?" spunta **Consenti sempre da questo computer** e premi **Consenti**.

## Sul PC - una volta sola
1. Se non c'è già: installa Git (`winget install Git.Git`) e Claude Code
   (PowerShell: `irm https://claude.ai/install.ps1 | iex`, poi `claude` e fai il login).
2. Scarica il progetto (se non ce l'hai già):
   `git clone https://github.com/blazebaal104/venice-game.git` e `cd venice-game`
3. `git fetch origin` e `git checkout cc/s21-perf-2`
4. (Facoltativo, Claude Code lo fa da solo se manca) `powershell -ExecutionPolicy Bypass -File handoff/setup.ps1`
   installa Java 17, l'Android SDK e adb. Poi `adb devices` deve mostrare il telefono come "device".

## Avvio
Nella cartella `venice-game`, sul branch `cc/s21-perf-2`, avvia `claude` e incolla il testo di `handoff/PROMPT.md`.
Il file `.claude/settings.json` di questo branch gli dà già i permessi per build, adb e git (ma non per scrivere
su main o toccare l'updater), così non si ferma a chiedere conferme durante la notte.
Se ti chiede comunque qualcosa all'inizio, rispondi e poi lascialo lavorare. Lascia PC e telefono accesi e collegati.

Domattina la chat Claude controlla da sola il branch, legge il report, pubblica le ottimizzazioni e prepara il prossimo passo.
