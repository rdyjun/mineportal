---- MODULE LoginGate ----
\* Home, trial, and multi. Saved servers are visible only while signed in.
\* Signing in through the gate opens multi. Signing out of multi returns home.
EXTENDS Integers

CONSTANT LEAVE

VARIABLES place, signedIn, gate

vars == <<place, signedIn, gate>>

Init ==
  /\ place = "home"
  /\ signedIn = FALSE
  /\ gate = FALSE

ShowHome ==
  /\ place' = "home"
  /\ gate' = FALSE
  /\ UNCHANGED signedIn

EnterTrial ==
  /\ place' = "trial"
  /\ gate' = FALSE
  /\ UNCHANGED signedIn

EnterMulti ==
  IF signedIn
  THEN /\ place' = "multi"
       /\ gate' = FALSE
       /\ UNCHANGED signedIn
  ELSE /\ gate' = TRUE
       /\ place' \in {"home", "multi"}
       /\ UNCHANGED signedIn

SignIn ==
  /\ ~signedIn
  /\ signedIn' = TRUE
  /\ IF gate
     THEN /\ gate' = FALSE
          /\ place' = "multi"
     ELSE UNCHANGED <<gate, place>>

SignOut ==
  /\ signedIn
  /\ signedIn' = FALSE
  /\ IF place = "multi"
     THEN IF LEAVE
          THEN /\ place' = "home"
               /\ gate' = FALSE
          ELSE UNCHANGED <<place, gate>>
     ELSE UNCHANGED <<place, gate>>

Next == ShowHome \/ EnterTrial \/ EnterMulti \/ SignIn \/ SignOut

Spec == Init /\ [][Next]_vars /\ WF_vars(SignIn)

Inv ==
  /\ place \in {"home", "trial", "multi"}
  /\ signedIn \in BOOLEAN
  /\ gate \in BOOLEAN
  /\ (place = "multi" /\ ~gate) => signedIn

\* The gate does not stay up forever while sign-in stays enabled.
GateClears == gate ~> ~gate

====
