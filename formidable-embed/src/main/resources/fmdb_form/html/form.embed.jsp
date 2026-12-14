<%@ page language="java" contentType="text/html;charset=UTF-8" %>
<%@ taglib prefix="template" uri="http://www.jahia.org/tags/templateLib" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<%--@elvariable id="currentNode" type="org.jahia.services.content.JCRNodeWrapper"--%>
<%--@elvariable id="renderContext" type="org.jahia.services.render.RenderContext"--%>
<%-- The bare page of one form, for an iframe on another website (formidable-embed). The form is Formidable's own
     default view, so its scripts, styles and submission are unchanged. EmbedFilter sets the frame-ancestors header
     and replaces the placeholders after the cache (allowed websites, the site's stylesheets, the classes around the
     form), so a change of the site's options needs no flush. --%>
<c:set var="title" value="${currentNode.properties['jcr:title'].string}"/>
<c:if test="${empty title}"><c:set var="title" value="${currentNode.displayableName}"/></c:if>
<!DOCTYPE html>
<html lang="${fn:escapeXml(renderContext.mainResourceLocale.language)}">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <meta name="robots" content="noindex, nofollow">
    <meta name="fmdbemb-hosts" content="@@FMDBEMB_HOSTS@@">
    <title>${fn:escapeXml(title)}</title>
    @@FMDBEMB_STYLES@@
    <link rel="stylesheet" href="${pageContext.request.contextPath}/modules/formidable-embed/css/embed.css">
</head>
<body>
<div id="fmdbemb-root" class="@@FMDBEMB_CLASSES@@">
    <template:module node="${currentNode}" view="default" editable="false"/>
</div>
<script src="${pageContext.request.contextPath}/modules/formidable-embed/javascript/embed-frame.js" defer></script>
</body>
</html>
