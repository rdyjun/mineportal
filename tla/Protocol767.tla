---- MODULE Protocol767 ----
\* Protocol 767 login on the phone.
\* Status other than 767 dies. Configuration keep-alive is answered as 4.
\* Known packs are acknowledged before play. Play keep-alive is 24.
EXTENDS Integers

CONSTANTS ANSWER_PACKS, CONFIG_KA

VARIABLES phase, packs, ka, steps

vars == <<phase, packs, ka, steps>>

MaxSteps == 6

Init ==
  /\ phase = "idle"
  /\ packs = "none"
  /\ ka = 0
  /\ steps = 0

Step(nextPhase, nextPacks, nextKa) ==
  /\ steps < MaxSteps
  /\ steps' = steps + 1
  /\ phase' = nextPhase
  /\ packs' = nextPacks
  /\ ka' = nextKa

Handshake ==
  /\ phase = "idle"
  /\ Step("status", packs, ka)

WrongProtocol ==
  /\ phase = "status"
  /\ Step("dead", packs, ka)

RightProtocol ==
  /\ phase = "status"
  /\ Step("login", packs, ka)

LoginSuccess ==
  /\ phase = "login"
  /\ Step("config", packs, ka)

KnownPacks ==
  /\ phase = "config" /\ packs = "none"
  /\ Step(phase, "pending", ka)

AckPacks ==
  /\ ANSWER_PACKS
  /\ phase = "config" /\ packs = "pending"
  /\ Step(phase, "acked", ka)

ConfigKeepAlive ==
  /\ phase = "config" /\ ka = 0
  /\ Step(phase, packs, CONFIG_KA)

Finish ==
  /\ phase = "config"
  /\ packs \in {"none", "acked"}
  /\ Step("play", packs, ka)

\* A server that sent known packs gets no answer, and the client enters play.
FinishUnanswered ==
  /\ ~ANSWER_PACKS
  /\ phase = "config" /\ packs = "pending"
  /\ Step("play", packs, ka)

PlayKeepAlive ==
  /\ phase = "play"
  /\ Step(phase, packs, 24)

Disconnect ==
  /\ phase \in {"login", "config", "play"}
  /\ Step("dead", packs, ka)

Next ==
  Handshake \/ WrongProtocol \/ RightProtocol \/ LoginSuccess \/ KnownPacks
  \/ AckPacks \/ ConfigKeepAlive \/ Finish \/ FinishUnanswered
  \/ PlayKeepAlive \/ Disconnect

Spec ==
  Init /\ [][Next]_vars /\ WF_vars(Handshake \/ WrongProtocol)

Inv ==
  /\ phase \in {"idle", "status", "login", "config", "play", "dead"}
  /\ packs \in {"none", "pending", "acked"}
  /\ ka \in {0, 4, 24}
  /\ steps \in 0..MaxSteps
  /\ phase = "config" => ka # 24
  /\ phase = "play" => packs # "pending"

LeftIdle == phase = "idle" ~> phase # "idle"

====
