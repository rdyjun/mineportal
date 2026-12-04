---- MODULE Share ----
\* One server-list share and the local list it merges into.
\* The row is readable while now < created + 7 and gone at the 7th day.
\* Merge and replace keep one row per address.
EXTENDS Integers, Sequences, FiniteSets

CONSTANTS EXACT, DEDUPE

VARIABLES now, created, expires, payload, local, incoming, visible, fetchAt

vars == <<now, created, expires, payload, local, incoming, visible, fetchAt>>

Lifetime == 7
Horizon == 8
Keys == {"a", "b"}

Init ==
  /\ now = 0
  /\ created = -1
  /\ expires = -1
  /\ payload = "none"
  /\ local = <<>>
  /\ incoming = <<"a">>
  /\ visible = "none"
  /\ fetchAt = -1

Create ==
  /\ now <= Horizon - Lifetime
  /\ payload' = "list"
  /\ created' = now
  /\ expires' = now + Lifetime
  /\ visible' = "none"
  /\ UNCHANGED <<now, local, incoming, fetchAt>>

Tick ==
  /\ now < Horizon
  /\ now' = now + 1
  /\ UNCHANGED <<created, expires, payload, local, incoming, visible, fetchAt>>

Readable ==
  /\ created >= 0
  /\ payload = "list"
  /\ IF EXACT THEN now < expires ELSE now <= expires

Fetch ==
  /\ fetchAt' = now
  /\ visible' = IF Readable THEN "list" ELSE "none"
  /\ IF created >= 0 /\ now >= expires
     THEN /\ created' = -1
          /\ payload' = "none"
          /\ expires' = -1
     ELSE UNCHANGED <<created, payload, expires>>
  /\ UNCHANGED <<now, local, incoming>>

Purge ==
  /\ created >= 0 /\ now >= expires
  /\ created' = -1
  /\ payload' = "none"
  /\ expires' = -1
  /\ visible' = "none"
  /\ UNCHANGED <<now, local, incoming, fetchAt>>

ChooseIncoming ==
  /\ incoming' \in {<<"a">>, <<"b">>, <<"a", "a">>, <<"a", "b">>}
  /\ UNCHANGED <<now, created, expires, payload, local, visible, fetchAt>>

Has(seq, key) == \E i \in 1..Len(seq) : seq[i] = key

\* Len >= 3 only bounds this model. The product share cap is 40
\* (ServerListMerge.MAX_SHARED_SERVERS). A device list is not capped by that number.
Add(seq, key) ==
  IF Len(seq) >= 3 THEN seq
  ELSE IF DEDUPE /\ Has(seq, key) THEN seq
  ELSE Append(seq, key)

Fold(seq, extra) ==
  IF Len(extra) = 0 THEN seq
  ELSE IF Len(extra) = 1 THEN Add(seq, extra[1])
  ELSE Add(Add(seq, extra[1]), extra[2])

Merge ==
  /\ local' = Fold(local, incoming)
  /\ UNCHANGED <<now, created, expires, payload, incoming, visible, fetchAt>>

Replace ==
  /\ local' = Fold(<<>>, incoming)
  /\ UNCHANGED <<now, created, expires, payload, incoming, visible, fetchAt>>

Next ==
  Create \/ Tick \/ Fetch \/ Purge \/ ChooseIncoming \/ Merge \/ Replace

Spec == Init /\ [][Next]_vars /\ WF_vars(Purge)

TypeOK ==
  /\ now \in 0..Horizon
  /\ created \in -1..Horizon
  /\ expires \in -1..(Horizon + Lifetime)
  /\ payload \in {"none", "list"}
  /\ visible \in {"none", "list"}
  /\ fetchAt \in -1..Horizon
  /\ local \in Seq(Keys)
  /\ Len(local) <= 3
  /\ incoming \in Seq(Keys)
  /\ Len(incoming) \in 1..2

NoDupes ==
  \A i, j \in 1..Len(local) : local[i] = local[j] => i = j

\* The fetch that returned a list ran before the 7th day. A later tick does not
\* rewrite that observation. Day 7 itself is already closed.
InsideWeek ==
  visible = "list" => created >= 0 /\ fetchAt < created + Lifetime

\* After purge or an expired fetch, the row is gone.
ExpiredGone ==
  created >= 0 => expires = created + Lifetime

Inv == TypeOK /\ NoDupes /\ InsideWeek /\ ExpiredGone

\* Once the clock reaches the deadline, fairness on purge removes the row.
Purged == (created >= 0 /\ now >= expires) ~> payload = "none"

====
