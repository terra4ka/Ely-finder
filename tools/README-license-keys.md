# ElytraFinder owner license keys

The client JAR contains only the Ed25519 public key. The private signing key is kept by the owner and must never be committed, uploaded to GitHub, or placed inside the mod JAR.

## Requirements

- Java 21
- The owner's private key file: `ElytraFinder-license-private.pem`

## Generate a license

Run from the repository root:

```powershell
java tools/ElytraKeyGen.java C:\path\to\ElytraFinder-license-private.pem day
java tools/ElytraKeyGen.java C:\path\to\ElytraFinder-license-private.pem week
java tools/ElytraKeyGen.java C:\path\to\ElytraFinder-license-private.pem month
```

The generated key expires 24 hours, 7 days, or 30 days after generation. Copy the full `EF1....` string into the License Key field in the mod's K menu.

Only someone holding the matching private key can generate accepted licenses. Do not share the private key.
