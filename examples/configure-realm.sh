#!/usr/bin/env sh
# Turns on the legal-acceptance required action for a realm with kcadm.sh.
# Usage: configure-realm.sh <realm>   (after kcadm.sh config credentials ...)
set -eu
realm=${1:?usage: configure-realm.sh <realm>}

# The configuration lives in realm attributes.
kcadm.sh update "realms/$realm" \
  -s 'attributes."legalAcceptance.documents"=terms' \
  -s 'attributes."legalAcceptance.terms.versions"=2026-09-01' \
  -s 'attributes."legalAcceptance.terms.url"=https://app.example/legal/terms?version={version}' \
  -s 'attributes."legalAcceptance.privacyUrl"=https://app.example/legal/privacy'

# Register the action (once per realm), enable it, and make it a default
# action so new users get it at registration.
kcadm.sh create authentication/register-required-action -r "$realm" \
  -s providerId=legal-acceptance -s 'name=Accept legal documents' || true
kcadm.sh update authentication/required-actions/legal-acceptance -r "$realm" \
  -s enabled=true -s defaultAction=true

# Turn off Keycloak's own terms action, which has no versions and fails the
# sign-in on decline.
kcadm.sh update authentication/required-actions/TERMS_AND_CONDITIONS -r "$realm" \
  -s enabled=false -s defaultAction=false
