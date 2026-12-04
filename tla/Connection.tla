---- MODULE Connection ----
\* One Minecraft socket owned by the device.
\* A new connect closes the previous socket and bumps the generation.
\* A drop retries at most 3 times. Disconnect, delete, and logout bump the
\* generation so a connect that already passed its check must not stay open.
EXTENDS Integers

CONSTANT ABANDON

VARIABLES gen, attempt, flight, socket, phase, stopped, present, loggedOut

vars == <<gen, attempt, flight, socket, phase, stopped, present, loggedOut>>

MaxRetry == 3
MaxGen == 4

Init ==
  /\ gen = 0
  /\ attempt = 0
  /\ flight = 0
  /\ socket = "none"
  /\ phase = "idle"
  /\ stopped = FALSE
  /\ present = TRUE
  /\ loggedOut = FALSE

live == flight = gen /\ ~stopped /\ present /\ ~loggedOut

Start ==
  /\ present /\ ~loggedOut /\ gen < MaxGen
  /\ gen' = gen + 1
  /\ attempt' = 0
  /\ stopped' = FALSE
  /\ flight' = gen'
  /\ socket' = "none"
  /\ phase' = "armed"
  /\ UNCHANGED <<present, loggedOut>>

\* The connect call already passed the generation check and then opens.
Bind ==
  /\ phase = "armed"
  /\ IF live
     THEN /\ socket' = "open"
          /\ phase' = "bound"
          /\ UNCHANGED flight
     ELSE /\ socket' = IF ABANDON THEN "none" ELSE "open"
          /\ phase' = IF ABANDON THEN "idle" ELSE "stuck"
          /\ flight' = IF ABANDON THEN 0 ELSE flight
  /\ UNCHANGED <<gen, attempt, stopped, present, loggedOut>>

Accept ==
  /\ phase = "bound" /\ live /\ socket = "open"
  /\ phase' = "open"
  /\ attempt' = 0
  /\ UNCHANGED <<gen, flight, socket, stopped, present, loggedOut>>

Drop ==
  /\ phase \in {"bound", "open"} /\ live /\ socket = "open"
  /\ attempt' = attempt + 1
  /\ IF attempt' <= MaxRetry
     THEN /\ phase' = "armed"
          /\ socket' = "none"
          /\ UNCHANGED flight
     ELSE /\ phase' = "idle"
          /\ socket' = "none"
          /\ flight' = 0
  /\ UNCHANGED <<gen, stopped, present, loggedOut>>

Stop(nextLoggedOut, nextPresent) ==
  /\ gen < MaxGen
  /\ gen' = gen + 1
  /\ stopped' = TRUE
  /\ socket' = "none"
  /\ phase' = IF phase = "armed" THEN "armed" ELSE "idle"
  /\ loggedOut' = nextLoggedOut
  /\ present' = nextPresent
  /\ UNCHANGED <<attempt, flight>>

Disconnect ==
  /\ present /\ ~loggedOut
  /\ Stop(loggedOut, present)

\* Delete is also a replace-import that drops the connected row.
Delete ==
  /\ present
  /\ Stop(loggedOut, FALSE)

Logout ==
  /\ ~loggedOut
  /\ Stop(TRUE, present)

Next == Start \/ Bind \/ Accept \/ Drop \/ Disconnect \/ Delete \/ Logout

Spec ==
  Init /\ [][Next]_vars /\ WF_vars(Bind) /\ WF_vars(Accept \/ Drop)

TypeOK ==
  /\ gen \in 0..MaxGen
  /\ attempt \in 0..MaxRetry + 1
  /\ flight \in 0..MaxGen
  /\ socket \in {"none", "open"}
  /\ phase \in {"idle", "armed", "bound", "open", "stuck"}
  /\ stopped \in BOOLEAN
  /\ present \in BOOLEAN
  /\ loggedOut \in BOOLEAN

Settled ==
  /\ phase = "open" => live /\ socket = "open"
  /\ phase = "bound" => live /\ socket = "open"
  /\ phase # "stuck"
  /\ attempt > MaxRetry => phase = "idle" /\ socket = "none" /\ flight = 0
  /\ (stopped \/ loggedOut \/ ~present) => socket = "none"

Inv == TypeOK /\ Settled

ArmedSettles == phase = "armed" ~> phase # "armed"
BoundSettles == phase = "bound" ~> phase # "bound"

====
