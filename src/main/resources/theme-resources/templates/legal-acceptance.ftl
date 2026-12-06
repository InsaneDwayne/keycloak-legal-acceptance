<#--
  Page of the legal-acceptance required action. Shipped in the extension JAR,
  so every login theme can render it; a theme can override it by adding its
  own legal-acceptance.ftl.

  Attributes:
    documentId   the document to decide on, e.g. "terms"
    version      its effective version, YYYY-MM-DD
    versionDate  the version as a date in the page's language
    documentUrl  link to exactly that version
    privacyUrl   link to the privacy policy (optional)
    isUpdate     the user accepted an older version before

  Messages are looked up per document: legalAcceptance.<documentId>.title,
  .introNew, .introUpdate ({0} = versionDate), .link ({0} = versionDate) and
  .declineHint. A new document only needs these keys.

  The form posts decision=accept|decline plus the document and version shown,
  so a decision always refers to the version the user saw. When the
  application started the action (kc_action), the user can cancel instead of
  declining.
-->
<#import "template.ftl" as layout>
<@layout.registrationLayout displayMessage=false; section>
<!-- template: legal-acceptance.ftl -->
    <#assign prefix = "legalAcceptance." + documentId + ".">
    <#if section = "header">
        ${msg(prefix + "title")}
    <#elseif section = "form">
    <div id="kc-legal-acceptance" class="${properties.kcContentWrapperClass!}">
        <p id="kc-legal-acceptance-intro">
            <#if isUpdate>${msg(prefix + "introUpdate", versionDate)}<#else>${msg(prefix + "introNew")}</#if>
        </p>
        <ul id="kc-legal-acceptance-links">
            <li>
                <a id="kc-legal-document-link" href="${documentUrl}" target="_blank" rel="noopener noreferrer">${msg(prefix + "link", versionDate)}</a>
            </li>
            <#if privacyUrl??>
            <li>
                <a id="kc-legal-privacy-link" href="${privacyUrl}" target="_blank" rel="noopener noreferrer">${msg("legalAcceptance.privacyLink")}</a>
            </li>
            </#if>
        </ul>
        <#if !isAppInitiatedAction??>
        <p id="kc-legal-acceptance-decline-hint">${msg(prefix + "declineHint")}</p>
        </#if>
    </div>
    <form id="kc-legal-acceptance-form" class="${properties.kcFormClass!}" action="${url.loginAction}" method="post">
        <input type="hidden" name="document" value="${documentId}"/>
        <input type="hidden" name="version" value="${version}"/>
        <div class="${properties.kcFormGroupClass!}">
            <div id="kc-form-buttons" class="${properties.kcFormButtonsClass!}">
                <button id="kc-accept" type="submit" name="decision" value="accept"
                        class="${properties.kcButtonClass!} ${properties.kcButtonPrimaryClass!} ${properties.kcButtonBlockClass!} ${properties.kcButtonLargeClass!}">${msg("legalAcceptance.accept")}</button>
                <#if isAppInitiatedAction??>
                <button id="kc-cancel" type="submit" name="cancel-aia" value="true"
                        class="${properties.kcButtonClass!} ${properties.kcButtonDefaultClass!} ${properties.kcButtonBlockClass!} ${properties.kcButtonLargeClass!}">${msg("doCancel")}</button>
                <#else>
                <button id="kc-decline" type="submit" name="decision" value="decline"
                        class="${properties.kcButtonClass!} ${properties.kcButtonDefaultClass!} ${properties.kcButtonBlockClass!} ${properties.kcButtonLargeClass!}">${msg("legalAcceptance.decline")}</button>
                </#if>
            </div>
        </div>
    </form>
    </#if>
</@layout.registrationLayout>
