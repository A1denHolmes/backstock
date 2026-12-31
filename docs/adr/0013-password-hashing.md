# 0013. Password hashing and resource limits

## Status

Accepted

## Date

2026-12-31

## Context

A database leak lets an attacker try passwords offline. Each guess should cost memory and CPU. The server pays
that cost too. Concurrent login attempts can exhaust the heap or occupy all available CPU, even with rate limits
per account and IP address.

Registration, administrator bootstrap, login and password changes must interpret the same password consistently.
Tightening the rules for choosing a password must still allow users to verify an existing one.

## Options considered

**Argon2id and scrypt** both impose a configurable memory cost. The
[OWASP Password Storage Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)
recommends Argon2id first and scrypt when Argon2id is unavailable. Spring Security supports both.

**bcrypt** fits legacy deployments, but its usual 72-byte input limit conflicts with accepting up to 128
Unicode code points. **PBKDF2** can raise CPU cost through iterations but lacks a comparable memory cost
setting. Backstock has no requirement to use either algorithm.

**Bouncy Castle and Password4j** both have Spring Security adapters. The Bouncy Castle adapter exposes all
five settings we need directly in the encoder constructor. With Password4j, setting these costs explicitly
requires configuring a separate Argon2 function. We measured the Bouncy Castle adapter locally.
We did not compare provider performance.

## Decision

### Stored format

Use Spring Security's `Argon2PasswordEncoder` with `bcprov-jdk18on`. Set the memory cost to 19 MiB
(19,456 KiB), iterations to 2 and parallelism to 1. This follows an OWASP Argon2id profile. Spring Security
7.1.3's `defaultsForSpringSecurity_v5_8()` uses 16 MiB. Generate a fresh 16-byte salt for each encoding
and derive a 32-byte hash.

Store the complete value returned by `DelegatingPasswordEncoder` in `users.password_hash`:

```text
{argon2id}$argon2id$v=19$m=19456,t=2,p=1$<base64-salt>$<base64-hash>
```

The prefix selects the encoder. The remaining fields supply the algorithm version, costs, salt and hash
for verification. Only `argon2id` is registered. A future migration must keep a verifier for existing
identifiers until all affected hashes have been replaced. The decorators forward `upgradeEncoding` so a
caller can check whether a stored value needs upgrading. Automatic rehashing on login is outside the MVP.

### Password input

Reject missing input and unpaired UTF-16 surrogates. Apply Unicode NFC with `java.text.Normalizer` before
counting code points and hashing, following the password guidance in
[NIST SP 800-63B-4](https://pages.nist.gov/800-63-4/sp800-63b.html#passwordver).
Preserve case and whitespace. Never truncate a password or impose character composition rules.

- **Choosing a password.** Registration, bootstrap and password changes must call
  `PasswordPolicy.normalizeNewPassword` for the 15–128 code point limit. The account flows must also check
  the normalized value against the blocklist and email before encoding. A password change must reject a new
  password equivalent to the current one after NFC. Any case folding for blocklist lookup applies only to
  the lookup key.
- **Verifying credentials.** Login and current-password verification accept 1–128 code points after NFC.
  They skip the new-password minimum, blocklist and email checks. The encoder normalizes both `encode` and
  `matches` inputs using these credential rules, so calling `encode` alone cannot enforce the new-password policy.

Account endpoints must separately bound request size before normalization. The normalized length limit
cannot bound the cost of reading the request.

### Concurrency and overload

Use one fair semaphore per application instance around both `encode` and `matches`. Unknown-user dummy
work must use the same encoder and share the limit. Perform permit acquisition and hashing outside database
transactions, without holding a connection or row locks. Release an acquired permit in `finally` before
starting database work. Restore the interrupt flag and propagate an interrupted wait as an error.

Start with **4 permits and a 500 ms acquisition timeout**. In the
[local benchmark](../../benchmarks/README.md), four permits delivered 63.52 matches/s at a P95 of 76 ms.
Eight delivered 63.56 matches/s at 150 ms and used nearly twice as much CPU. With 12 workers and four
permits, a 250 ms wait timed out 10 times in 5,642 attempts. A 500 ms wait had no timeouts in 5,450
attempts or in 240 burst requests. Extending the wait to one second showed no additional benefit.

An acquisition timeout raises `PasswordHashingOverloadedException`. Spring MVC returns HTTP 503 with
`Retry-After: 1` and a fixed public problem detail. The header suggests a delay in seconds for the client.
The server's acquisition timeout covers only the wait for a permit.

## Consequences

- The 19 MiB memory cost is only one part of process memory. The isolated JVM reached about 608 MiB
  peak RSS with four workers and a 512 MiB heap. Recheck the limits under deployment CPU and memory
  constraints, with application traffic, and again when introducing virtual threads in phase 5.
- The semaphore limits active operations. A timed wait bounds each caller's wait but leaves the number
  of waiting requests unbounded. Rate limits and request size limits remain necessary.
- Keep credentials, hashes and tokens out of logs, validation errors and HTTP error responses. Normalization
  can create immutable Java strings. We cannot guarantee erasure of their contents from memory.
