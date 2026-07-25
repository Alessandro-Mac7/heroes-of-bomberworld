# Codice originale (2017)

Il progetto Eclipse/Swing da cui parte la riscrittura. **Non è nel build e non va modificato.**

Serve come riferimento su ciò che non è documentato altrove:

- `legacy/src/system/GameConfig.java` — legenda dei caratteri della mappa e costanti di gioco
- `legacy/src/manager/LevelState.java` — regole: leva → botola, punteggi, condizioni di vittoria
- `legacy/src/world/object/Bomb.java` — propagazione dell'esplosione
- `legacy/src/world/object/Player.java` — statistiche dei 3 personaggi (velocità, bombe, vite)
- `legacy/editor/editor/MyMenu.java` — formato di salvataggio dei livelli custom

I sorgenti sono in ISO-8859-1 e targettano Java 8. Entrambe le cose sono volutamente lasciate
com'erano: convertirli sarebbe lavoro su codice destinato a sparire.
