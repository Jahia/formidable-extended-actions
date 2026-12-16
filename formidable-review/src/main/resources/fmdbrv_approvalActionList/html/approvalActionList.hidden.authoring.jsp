<%@ page contentType="text/html; charset=UTF-8" language="java" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<%@ taglib prefix="fmt" uri="http://java.sun.com/jsp/jstl/fmt" %>
<%@ taglib prefix="jcr" uri="http://www.jahia.org/tags/jcr" %>
<%@ taglib prefix="template" uri="http://www.jahia.org/tags/templateLib" %>
<%--@elvariable id="currentNode" type="org.jahia.services.content.JCRNodeWrapper"--%>
<%--@elvariable id="renderContext" type="org.jahia.services.render.RenderContext"--%>
<%--@elvariable id="url" type="org.jahia.services.render.URLGenerator"--%>
<%-- The actions on approval of a form, as a zone of the Page Builder under the form (ApprovalActionsZoneFilter). It
     uses the classes of Formidable's own actions zone, so it looks the same: each action shows its Formidable card,
     and the list's create button offers the form action types. Nothing is written outside edit mode. --%>
<c:if test="${renderContext.editMode}">
    <c:set var="actions" value="${jcr:getChildrenOfType(currentNode, 'fmdbmix:formAction')}"/>
    <c:set var="count" value="${fn:length(actions)}"/>
    <fmt:message key="fmdbrv.zone.heading" var="heading"><fmt:param value="${count}"/></fmt:message>
    <aside class="fmdb-authoring-actions fmdbrv-approval-actions" aria-label="${fn:escapeXml(heading)}">
        <div class="fmdb-authoring-actions-header">
            <span class="fmdb-authoring-actions-title">
                <img class="fmdb-authoring-actions-glyph" src="<c:url value='${url.currentModule}/icons/fmdbrv_approvalActionList.png'/>" alt="" width="16" height="16"/>
                ${fn:escapeXml(heading)}
            </span>
            <span class="fmdb-authoring-actions-hint">
                <fmt:message key="${count > 0 ? 'fmdbrv.zone.inOrder' : 'fmdbrv.zone.notLive'}"/>
            </span>
        </div>
        <c:if test="${count == 0}">
            <p class="fmdb-authoring-actions-empty"><fmt:message key="fmdbrv.zone.empty"/></p>
        </c:if>
        <c:if test="${count > 0}">
            <ol class="fmdb-authoring-actions-list">
                <c:forEach items="${actions}" var="action">
                    <li class="fmdb-authoring-actions-item"><template:module node="${action}" view="hidden.authoring"/></li>
                </c:forEach>
            </ol>
        </c:if>
        <template:module path="*"/>
    </aside>
    <%-- The zone sits beside the form, not in it (the form is a client island), so it cannot inherit the width the
         site's theme gives the form: it takes the form's rendered width, on the list's Page Builder box so that the
         selection frame matches, and follows it. Without a form in the enclosing box it keeps its full width. --%>
    <script>
        (function (script) {
            var zone = script.previousElementSibling;
            var box = zone.closest('[jahiatype="module"]') || zone;
            var form = null;
            for (var parent = box.parentElement; parent && !form; parent = parent.parentElement) {
                form = parent.querySelector('form.fmdb-form');
            }
            if (!form) {
                return;
            }
            var fit = function () {
                box.style.maxWidth = form.getBoundingClientRect().width + 'px';
            };
            fit();
            if (window.ResizeObserver) {
                new ResizeObserver(fit).observe(form);
            }
        })(document.currentScript);
    </script>
</c:if>
