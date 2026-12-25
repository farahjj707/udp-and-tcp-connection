# PeerConnect - Skype-inspired hybrid TCP/UDP desktop messenger

**Course:** Computer Networks I (10636454), An-Najah National University
**Group:** Farah Jaber (12324311) and Tala Jaber (12324406)

Java 17+ / Swing, standard library only. A central TCP server handles login, presence, peer discovery and
optional message relaying. Chat messages can go **UDP peer-to-peer** (server not involved, with ACK, two retries
and duplicate filtering) or **TCP via the server**. The transport is chosen with a selector in the chat window.

## Package layout
| Folder / file | Content |
|---|---|
| `server/` | Server sources (`Main`, `Server`, `ClientHandler`, `Session`, `AccountManager`, `ChatService`, `Protocols`, `ServerGUI`) |
| `client/` | Client sources (`ClientMain`, `ClientGUI`, `ClientConnection`, `Protocol`) |
| `config/users.txt` | Demo accounts: username, salt, salted SHA-256 hash (no plaintext) |
| `screenshots/` | Evidence images used by the reports (numbered) |
| `docs/ProjectReport.pdf` | Project report |
| `docs/TestCases.pdf` | Test cases with expected / actual results and evidence |
| `DemoVideo.mp4` | Screen recording of the demo (about 4 minutes) |
| `GroupInfo.txt` | Names and registration numbers of both students |

## Build (Java 17 or newer)
From the package root:

    # Linux / macOS
    mkdir -p out && javac -encoding UTF-8 -d out server/*.java client/*.java
    # Windows PowerShell
    mkdir out; javac -encoding UTF-8 -d out server\*.java client\*.java

(`server/` and `client/` each contain their own copy of the protocol helper class, with different file names
`Protocols.java` / `Protocol.java`, so both compile together into one `out` folder.)

## Run
1. **Start the server** from the package root (so `config/users.txt` is found):

       java -cp out Main

   In the server window keep Bind IP `0.0.0.0` and Port `5000`, then press **Start**.
2. **Start each client** in a separate terminal (run at least three):

       java -cp out ClientMain

   Server `127.0.0.1`, Port `5000`, then log in with a demo account. For separate machines or a virtual network
   (ZeroTier / Tailscale) enter the server machine's (virtual) IP instead of `127.0.0.1`.
3. Select a contact, choose the transport (**UDP P2P** or **TCP via Server**) and send.
4. To demo packet loss: tick **Simulate UDP loss** on the receiving client, then send to it by UDP.
   The sender shows attempt 1/3, 2/3, 3/3 and then *Failed*.

## Demo accounts (classroom testing only)
| User | Password |
|---|---|
| alice | alice123 |
| bob | bob123 |
| carol | carol123 |
| dave | dave123 |
| erin | erin123 |

Passwords are stored only as salted SHA-256 hashes in `config/users.txt` and are never written to the server log.

## Message format (summary)
TCP: one UTF-8 line per frame, `COMMAND<TAB>key=value<TAB>key=value`, values URL-encoded.
UDP: one datagram = one frame with id, from, to, ts, type, payload (`CHAT_UDP`, `ACK_UDP`).
Full specification and examples: `docs/ProjectReport.pdf`.

## Known limitation
Authentication is sent over unencrypted TCP (allowed for local classroom testing only); UDP messages are not encrypted.

## Two-host Tailscale validation (22 November 2026)
Server host 100.108.113.46:5000 (bob); remote client 100.87.110.70 (alice). Both UDP ACK and TCP relay passed in both directions. Remote TCP port test passed. Ping samples: 3/4 and 4/4 replies. See ProjectReport.pdf section 8.1 and TestCases.pdf TC-12–TC-16. The original demo video documents the earlier localhost demonstration; new evidence is in screenshots/19–24.
