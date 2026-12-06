# Security policy

## Supported versions

Only the latest release gets security fixes. Please upgrade before reporting.

## Reporting a vulnerability

Please don't open a public issue. Report it privately through
[GitHub's private vulnerability reporting](https://github.com/InsaneDwayne/keycloak-legal-acceptance/security/advisories/new).

Include what you can of:

- the extension and Keycloak versions
- the `legalAcceptance.*` realm attributes and the required action settings
- steps to reproduce, and what an attacker gains

This is a spare-time project. You'll usually get a first answer within a
week. Once a fix is released, the advisory is published and you're credited
if you want to be.

## Scope

In scope: ways to record a decision for another user or for a version the
user wasn't shown, to change or remove existing history entries, to skip the
page while a decision is due, a crash or excessive load caused by user input,
or anything that affects Keycloak beyond this required action.

Not security issues, please open a normal issue:

- behaviour that is documented, such as users who declined not being asked
  again at every sign-in, or a document with an invalid configuration being
  skipped.
- wording of the bundled texts. They are not legal advice; override them in
  your theme.

Vulnerabilities in Keycloak itself go to the Keycloak project, see its
[security policy](https://github.com/keycloak/keycloak/security/policy).
