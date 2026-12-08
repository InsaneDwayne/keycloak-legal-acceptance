# Keycloak Legal Acceptance

Ask users to accept the current version of your terms of service, and keep
proof of what they accepted.

- **Versioned documents.** Each version is the date it takes effect. When a
  new version takes effect, every user is asked again at their next sign-in.
- **Accept ahead.** Users can accept a version before its date, from your app
  or at sign-in in the days before, so nobody is caught out on the day it
  takes effect.
- **Proof, kept on the user.** Every accept and decline is appended to a
  history on the Keycloak user: which version, when, and in which language
  the page was shown.
- **Declining doesn't lock anyone out.** The decision is recorded and the
  sign-in continues; your application decides what a user who declined may
  do. Users can accept later from your app (application-initiated action).
- **Several documents.** Configuration and attributes are keyed by document
  id, so adding a second document is configuration plus a few messages.

## Why not Keycloak's terms and conditions?

Keycloak's built-in `TERMS_AND_CONDITIONS` required action stores one
timestamp, knows no versions, and fails the sign-in when the user declines.
It can't ask again when the terms change, and it can't tell you which text a
user agreed to.

## Acceptance, not consent

This extension records **acceptance of a contract** (Art. 6(1)(b) GDPR), not
consent. GDPR consent can be withdrawn at any time without disadvantage;
declining the terms of a contract has consequences. That's why there is an
explicit Decline button, why declining is kept in the history, and why the
privacy policy is only linked, never "accepted". For consent (newsletters,
tracking), use something else.

## Quick start

**1. Install.** Download the JAR from
[Releases](https://github.com/InsaneDwayne/keycloak-legal-acceptance/releases)
and put it into `/opt/keycloak/providers/`. For example, with Docker:

```dockerfile
FROM quay.io/keycloak/keycloak:26.2.5
ADD --chmod=644 --checksum=sha256:<sha> \
  https://github.com/InsaneDwayne/keycloak-legal-acceptance/releases/download/v0.2.0/keycloak-legal-acceptance-0.2.0.jar \
  /opt/keycloak/providers/
```

If you start Keycloak with `start --optimized`, run `kc.sh build` after adding
the JAR.

**2. Configure the realm** with realm attributes (see below), for example
with OpenTofu/Terraform:

```hcl
resource "keycloak_realm" "this" {
  # ...
  attributes = {
    "legalAcceptance.documents"      = "terms"
    "legalAcceptance.terms.versions" = "2026-09-01"
    "legalAcceptance.terms.url"      = "https://app.example/legal/terms?version={version}"
    "legalAcceptance.privacyUrl"     = "https://app.example/legal/privacy"
  }
}
```

**3. Enable the required action** `legal-acceptance` ("Accept legal
documents") under _Authentication → Required actions_. Turn on _Set as
default action_ so new users get it at registration, and turn off _Terms and
Conditions_:

```hcl
resource "keycloak_required_action" "legal_acceptance" {
  realm_id       = keycloak_realm.this.id
  alias          = "legal-acceptance"
  enabled        = true
  default_action = true
}
```

[examples/configure-realm.sh](examples/configure-realm.sh) does steps 2 and
3 with `kcadm.sh`.

## Configuration

All settings are realm attributes:

| Realm attribute                  | Example                                             | Meaning                                                                                      |
| -------------------------------- | --------------------------------------------------- | -------------------------------------------------------------------------------------------- |
| `legalAcceptance.documents`      | `terms`                                             | Comma-separated ids of the documents users must accept.                                      |
| `legalAcceptance.<doc>.versions` | `2026-09-01,2027-03-01`                             | All versions of the document, comma-separated `YYYY-MM-DD`: the date each version takes effect. |
| `legalAcceptance.<doc>.url`      | `https://app.example/legal/terms?version={version}` | Link to one version; `{version}` is replaced by it.                                          |
| `legalAcceptance.<doc>.announceDays` | `30`                                            | Optional. Days before the upcoming version takes effect that users are asked at sign-in to accept it early. Default `0`: never asked early. |
| `legalAcceptance.privacyUrl`     | `https://app.example/legal/privacy`                 | Optional link to the privacy policy, shown for information. Nothing to accept.               |

- The **effective version** of a document is the newest one whose date is
  today or earlier, **in UTC**. You can add a version with a future date
  early; users must decide on it from that date on.
- The **upcoming version** is the oldest one whose date is after today
  (UTC). Users can accept it ahead, see
  [Accepting ahead](#accepting-a-version-ahead-of-its-date).
- Document ids are lowercase letters, digits and single hyphens (`terms`,
  `data-processing`).
- Links must be absolute `http(s)` URLs.
- **A broken configuration never locks users out.** If a document's settings
  are missing or invalid (e.g. `2026-02-30`), Keycloak logs one warning and
  doesn't ask for that document until it's fixed. The other documents still
  apply. An invalid `announceDays` (not a whole number from 0 to 9999) is
  logged the same way and only turns off asking early.

Why realm attributes and not the required action's own settings? Keycloak
only stores the settings a required action declares up front, and these keys
depend on your document ids.

## When users are asked

At every sign-in, the action is added for a user when, for any document,
there is an effective version **and** the user accepted none or an older one
**and** didn't decline the effective version.

| Situation                                    | Asked at sign-in?         |
| -------------------------------------------- | ------------------------- |
| New user                                     | yes (and at registration) |
| Accepted the effective version               | no                        |
| Accepted an older version                    | yes, as an update         |
| Declined the effective version               | **no**                    |
| Declined an older version, a newer one is in effect | yes                |
| Only future versions configured              | no, unless in the announcement window |
| Accepted the effective version, a newer one is upcoming | only in the announcement window, with Later |
| Accepted the upcoming version ahead          | no, also not on its date  |

A user who declined isn't asked at every sign-in again. Your application
reads their attributes and offers to accept from the app (below).

The page shows one document at a time with Accept and Decline, a link to
exactly the version in effect, and the privacy policy link. With several
documents due, the user goes through them one after another, effective
versions first.

## Accepting a version ahead of its date

A user who has accepted the effective version can accept the upcoming one
before it takes effect. On its date they simply stay accepted: no prompt,
nothing for your app to block. A user who still owes a decision on the
effective version is always offered that one first.

- **From the application**, at any time: the
  [application-initiated action](#accepting-from-the-application) offers the
  upcoming version with Accept and Cancel. Your app decides when to show a
  notice for it.
- **At sign-in**, only with `announceDays` set: from that many days before
  the date, the page offers the upcoming version with **Accept** and
  **Later**. Later records nothing and finishes the sign-in; the user is
  asked again at their next sign-in until the date.

A version that isn't in effect can't be declined: the page has no Decline
for it, and a submitted decline is refused. A user who ignores or postpones
the early prompt is asked on the date like everyone else, and can decline
then.

Accepting ahead is recorded like any acceptance: `accepted_version` becomes
the upcoming version, `declined_version` is removed and an entry is appended
to the history. Your application compares versions as dates
(`accepted_version >= effective version`), so it sees the user as accepted
from the date on.

## What is stored on the user

Per document id `<doc>`:

| Attribute                     | Kind                       | Content                                                         |
| ----------------------------- | -------------------------- | --------------------------------------------------------------- |
| `legal_<doc>_accepted_version` | single                    | Newest accepted version, e.g. `2026-09-01`.                     |
| `legal_<doc>_declined_version` | single                    | Version the user declined; removed when they accept one.        |
| `legal_<doc>_history`          | multi-valued, append-only | One entry per decision, see below.                              |

A hyphen in the document id becomes an underscore in attribute names
(`data-processing` → `legal_data_processing_history`).

History entries look like this:

```text
v1;2026-09-01;accepted;de;1788220800
v1;<version>;<accepted|declined>;<locale>;<epochSeconds>
```

- `v1` is the format version.
- `locale` is the BCP 47 tag of the language the page was shown in, so you
  know whether the user read, say, the German or the English text.
- The extension only ever appends entries. They go away with the user, when
  the account is deleted.
- Submitting the same decision twice (double click, browser back) adds one
  entry, not two.
- Accepting never lowers `accepted_version`. Declining a version the user
  already accepted is ignored.

To let administrators see the attributes but nobody edit them, declare them
in the realm's user profile with `view = ["admin"]`, `edit = []`, and
`legal_<doc>_history` as multi-valued. Users never see or change them in the
account console.

## Accepting from the application

The action supports application-initiated actions. To let a user who
declined accept after all, or a user accept the upcoming version ahead,
send them to the authorization endpoint with `kc_action=legal-acceptance`:

```text
https://keycloak.example/realms/<realm>/protocol/openid-connect/auth
  ?client_id=<client>&redirect_uri=<uri>&response_type=code&scope=openid
  &kc_action=legal-acceptance
```

The page offers, in this order, the effective version if the user hasn't
accepted it (declined or not), else the upcoming version if there is one
and the user hasn't accepted it yet. It has Accept and Cancel (no Decline).
Accepting records the decision and removes `declined_version`; cancelling
records nothing. With nothing to accept, the action ends right away. Your
app gets the usual `kc_action_status` (`success` or `cancelled`). As with
every application-initiated action, Keycloak asks the user to sign in again
if their last sign-in is older than five minutes.

## Events

The required action's event (`CUSTOM_REQUIRED_ACTION`) gets the details
`legal_document`, `legal_version` and `legal_decision` (`accepted`,
`declined`, or `postponed` when the user chose Later; nothing is recorded on
the user then). Enable the event
type to see decisions in the admin console. Events expire; they're for
operations. The user attributes are the record.

## Texts and themes

The page `legal-acceptance.ftl` and English and German texts ship in the JAR
and work with any login theme based on `<@layout.registrationLayout>`. A
theme can override the template and any message. The texts are per document:

| Key                                    | Used for                                          |
| -------------------------------------- | ------------------------------------------------- |
| `legalAcceptance.<doc>.title`          | Page title                                        |
| `legalAcceptance.<doc>.introNew`       | Intro for users who never accepted                |
| `legalAcceptance.<doc>.introUpdate`    | Intro for an update; `{0}` is the version's date  |
| `legalAcceptance.<doc>.introUpcoming`  | Intro for an upcoming version; `{0}` is the date it takes effect |
| `legalAcceptance.<doc>.link`           | Link to the document; `{0}` is the version's date |
| `legalAcceptance.<doc>.declineHint`    | What declining means                              |
| `legalAcceptance.accept` / `.decline` / `.later` | Buttons                                 |
| `legalAcceptance.privacyLink`          | Privacy policy link                               |

The template gets `isUpcoming` next to `isUpdate`; for an upcoming version,
`version`, `versionDate` and `documentUrl` refer to it. A theme that
overrides `legal-acceptance.ftl` should show Later instead of Decline when
`isUpcoming` is set (see the bundled template). An older override keeps
working, but its Decline button only shows the page again for an upcoming
version.

The bundled texts cover the document id `terms`. For another document, add
its six keys to your theme's messages. The bundled texts are not legal
advice; adapt them to your terms.

## Privacy

The extension stores only the attributes above: document version, decision,
page language and time. No IP address, no user agent; they aren't needed as
proof and would be extra personal data. Nothing leaves Keycloak.

## Compatibility

Built for Keycloak 26.2.5 and later, on Java 21. It uses Keycloak's
internal required action SPI, which may change between Keycloak releases.
Each release is tested against the latest patch of every Keycloak minor
from 26.2 on; its [release notes](https://github.com/InsaneDwayne/keycloak-legal-acceptance/releases)
list the exact versions.

## Development

```sh
just build                       # or: mvn verify
just integration-test 26.8.2     # needs Docker
```

The JAR is written to `target/`. The integration tests sign in through the
real login pages, see
[integration-tests/compose.yaml](integration-tests/compose.yaml). Releases are
described in [docs/releasing.md](docs/releasing.md). The dev container is
described in [docs/development.md](docs/development.md).

## Security

Please report vulnerabilities privately, not as issues; see
[SECURITY.md](SECURITY.md).

## License

[Apache-2.0](LICENSE)
