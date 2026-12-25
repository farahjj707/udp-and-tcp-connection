# PeerConnect – TCP & UDP Communication System

## Overview

PeerConnect is a Java-based networking application that enables multiple clients to communicate using TCP and UDP protocols through an interactive graphical user interface (GUI).

The project was developed for the Computer Networks course to demonstrate socket programming, client-server architecture, reliable communication, and connectivity across different networks.

## Features

- Multi-client communication.
- TCP messaging through a central server.
- Reliable UDP communication using acknowledgments and retransmissions.
- User authentication and login validation.
- Online user management.
- Heartbeat mechanism for connection monitoring.
- Server announcements and broadcasting.
- Graphical interfaces for both server and clients.
- Internet-wide connectivity using Tailscale.

## Technologies

- Java
- Java Swing
- TCP/IP
- UDP
- Socket Programming
- Multithreading
- Tailscale

## Developers

- Farah Jaber
- Tala Jaber

## Academic Project

Computer Engineering – Computer Networks Course.

## Network architecture

![PeerConnect communication model](docs/architecture.svg)

### Automated tests

GitHub Actions compiles the server and client and runs a loopback test with an isolated test account, testing escaping, login and heartbeat. For local execution, use Java 21:
```sh
mkdir -p build
javac -d build "PeerConnect_12324311_12324406_Final/PeerConnect_12324311_12324406"/client/*.java "PeerConnect_12324311_12324406_Final/PeerConnect_12324311_12324406"/server/*.java tests/NetworkSmokeTest.java
java -Djava.awt.headless=true -cp build NetworkSmokeTest
```

Example existing application screenshot (local demo):
![Server application demo](PeerConnect_12324311_12324406_Final/PeerConnect_12324311_12324406/screenshots/17_server_gui_started.png)

Demo account files and plaintext TCP credentials are for local educational use. Do not reuse real passwords or expose the demo server to the public Internet without transport encryption, rate limiting and hardened authentication.
