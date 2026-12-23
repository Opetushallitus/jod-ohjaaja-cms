<%@ page import="com.liferay.portal.kernel.language.LanguageUtil" %>
<%@ page import="com.liferay.portal.kernel.servlet.SessionErrors" %>
<%@ page import="com.liferay.portal.kernel.servlet.SessionMessages" %>
<%@ page import="fi.okm.jod.ohjaaja.cms.features.client.Feature" %>
<%@ page import="jakarta.portlet.PortletRequest" %>
<%@ page import="java.util.Map" %>
<%@include file="init.jsp" %>
<%
  Map<Feature, Boolean> featureFlags = (Map<Feature, Boolean>) request.getAttribute("featureFlags");
  PortletRequest portletRequest = (PortletRequest) request.getAttribute("jakarta.portlet.request");
%>

<div class="container bg-white mt-4 p-5" id="<portlet:namespace />features">
  <h2>
    <liferay-ui:message key="features.page.title"/>
  </h2>
  <p>
    <liferay-ui:message key="features.page.description"/>
  </p>

  <% if (!SessionErrors.isEmpty(portletRequest)) { %>
  <div class="alert alert-danger">
    <ul>
      <c:forEach var="error" items="<%=SessionErrors.keySet(portletRequest)%>">
        <li><liferay-ui:message key="${error}"/></li>
      </c:forEach>
    </ul>
  </div>
  <% } %>

  <% if (!SessionMessages.isEmpty(portletRequest)) { %>
  <div class="alert alert-success">
    <ul>
      <c:forEach var="message" items="<%=SessionMessages.keySet(portletRequest)%>">
        <li><liferay-ui:message key="${message}"/></li>
      </c:forEach>
    </ul>
  </div>
  <% } %>

  <% if (featureFlags != null) { %>
  <table class="table table-striped">
    <thead>
    <tr>
      <th><liferay-ui:message key="features.feature"/></th>
      <th><liferay-ui:message key="features.state"/></th>
      <th style="width: 180px"><liferay-ui:message key="features.actions"/></th>
    </tr>
    </thead>
    <tbody>
    <% for (Map.Entry<Feature, Boolean> featureFlag : featureFlags.entrySet()) {
      String featureKey = "features.feature." + featureFlag.getKey().name();
      String featureName = LanguageUtil.get(request, featureKey);
      boolean enabled = featureFlag.getValue();
    %>
    <portlet:actionURL name="setFeatureFlag" var="setFeatureFlagURL">
      <portlet:param name="feature" value="<%=featureFlag.getKey().name()%>"/>
      <portlet:param name="enabled" value="<%=Boolean.toString(!enabled)%>"/>
    </portlet:actionURL>
    <tr>
      <td>
        <strong><%=featureName%></strong>
        <div class="text-secondary"><liferay-ui:message key='<%=featureKey + ".description"%>'/></div>
      </td>
      <td>
        <% if (enabled) { %>
        <span class="label label-success"><liferay-ui:message key="features.enabled"/></span>
        <% } else { %>
        <span class="label label-secondary"><liferay-ui:message key="features.disabled"/></span>
        <% } %>
      </td>
      <td>
        <aui:button
            value='<%= enabled ? themeDisplay.translate("features.button.disable") : themeDisplay.translate("features.button.enable") %>'
            data-url="${setFeatureFlagURL}"
            data-msg='<%= LanguageUtil.format(request, enabled ? "features.confirm.disable" : "features.confirm.enable", featureName) %>'
            cssClass='<%= enabled ? "btn btn-secondary btn-sm js-confirm-action" : "btn btn-primary btn-sm js-confirm-action" %>'/>
      </td>
    </tr>
    <% } %>
    </tbody>
  </table>
  <% } %>
</div>

<aui:script>
  (function () {
    document.getElementById('<portlet:namespace />features').addEventListener('click', function (event) {
      const button = event.target.closest('.js-confirm-action');
      if (!button) {
        return;
      }

      event.preventDefault();

      const url = button.getAttribute('data-url');
      const message = button.getAttribute('data-msg');

      if (url && confirm(message)) {
        window.location.href = url;
      }
    });
  })();
</aui:script>
