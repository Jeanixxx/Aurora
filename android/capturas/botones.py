"""0.33: los dos botones que llaman a Aurora, con el teléfono virtual bloqueado con PIN y la pantalla apagada.

El de los audífonos se imita con la misma orden que manda el Bluetooth de Android (VOICE_COMMAND); el de encendido, con la tecla del
asistente. El emulador no tiene audífonos ni sonido: aquí se revisa que abre, que Android le presta el micrófono sin desbloquear, que no se
queda oyendo y que el teléfono sigue bloqueado. Oír por los audífonos solo se puede probar en un teléfono de verdad.
"""
import re, time

PIN = "2468"


def corre(T):
    sh, revisa, foto = T.sh, T.revisa, T.foto
    servicio = lambda: sh(f"dumpsys activity services {T.paq}/.CarVoiceService")
    oyendo = lambda: "isForeground=true" in servicio()
    bloqueado = lambda: re.search(r"\bshowing=true", sh("dumpsys window policy")) is not None
    enfrente = lambda: sh("dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity:'").strip()
    es_voz = lambda x: "CarActivity" in x or "BotonAudifonos" in x   # Android la nombra como la puerta por la que entró
    dice = lambda: re.findall(r"android\.text=\S+ \((.*?)\)", sh(f"dumpsys notification --noredact | grep -A60 'pkg={T.paq}'"))[:1]

    def hasta(f, seg):
        fin = time.time() + seg
        while time.time() < fin:
            if f(): return True
            time.sleep(.5)
        return False

    def duerme():
        sh("input keyevent KEYCODE_SLEEP"); time.sleep(3)
        revisa("quedó bloqueado", bloqueado(), sh("dumpsys window policy | grep -E 'showing|secure'"))

    def una(que, manda, n):
        sh("logcat -c"); manda()
        revisa(f"{que}: abre encima del bloqueo", hasta(lambda: es_voz(enfrente()), 12), enfrente())
        revisa(f"{que}: enciende la pantalla", "mWakefulness=Awake" in sh("dumpsys power | grep mWakefulness="))
        revisa(f"{que}: Android le presta el micrófono", hasta(oyendo, 8), servicio()[:600] + "\n".join(l for l in sh("logcat -d").splitlines() if "aurora" in l.lower())[-900:])
        foto(n)
        revisa(f"{que}: no desbloquea el teléfono", bloqueado())

    def acaba(que):
        t0, visto = time.time(), []

        def apagada():   # de paso apunta por dónde va («Te escucho…», «Hablando…»)
            d = dice()
            if d and (not visto or visto[-1][1] != d[0]): visto.append((round(time.time() - t0), d[0]))
            return "ServiceRecord" not in servicio()
        ok = hasta(apagada, 90); print("   pasó por:", visto)
        revisa(f"{que}: al terminar se apaga sola", ok, "\n".join(l for l in sh("logcat -d").splitlines() if re.search(r"SpeechRec|RecognitionS|TextToSpeech|aurora", l))[-900:]); time.sleep(1.5)
        revisa(f"{que}: y no deja nada abierto encima del bloqueo", not es_voz(enfrente()) and bloqueado(), enfrente())
        if not ok: sh(f"am startservice -a com.aurora.CAR_STOP {T.paq}/.CarVoiceService"); time.sleep(2)   # forzar el cierre le quitaría el puesto de asistente

    print("quién atiende el botón de los audífonos:", re.findall(r"packageName=(\S+)", sh("cmd package query-activities -a android.intent.action.VOICE_COMMAND -c android.intent.category.DEFAULT")))
    sh(f"cmd role add-role-holder android.app.role.ASSISTANT {T.paq}"); time.sleep(2)
    revisa("Aurora queda como asistente", T.paq in sh("settings get secure voice_interaction_service"), sh("settings get secure voice_interaction_service"))
    sh(f"locksettings set-pin {PIN}")
    try:
        duerme()
        audifonos = lambda: sh(f"am start -a android.intent.action.VOICE_COMMAND -n {T.paq}/.BotonAudifonos")
        una("botón de los audífonos", audifonos, "40-audifonos-bloqueado")
        audifonos(); time.sleep(1); revisa("presionarlo dos veces no lo rompe", oyendo() and "FATAL EXCEPTION" not in sh("logcat -d"))
        acaba("botón de los audífonos")
        duerme()
        una("botón de encendido", lambda: (sh("input keyevent KEYCODE_WAKEUP"), time.sleep(1), sh("input keyevent KEYCODE_ASSIST")), "41-encendido-bloqueado")
        w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
        sh(f"input tap {w // 2} {h - 170}"); revisa("«Terminar» la apaga", hasta(lambda: "ServiceRecord" not in servicio(), 6), servicio()[:400]); time.sleep(1.5); foto("42-terminar")
        revisa("y el teléfono sigue bloqueado", bloqueado())
        revisa("los botones no cierran la app", "FATAL EXCEPTION" not in sh("logcat -d"), [l for l in sh("logcat -d").splitlines() if "E AndroidRuntime" in l][:12])
    finally:
        sh(f"locksettings clear --old {PIN}"); sh("input keyevent KEYCODE_WAKEUP"); sh("wm dismiss-keyguard"); time.sleep(2)
