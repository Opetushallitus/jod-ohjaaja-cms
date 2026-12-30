<%@ page import="com.liferay.portal.kernel.backgroundtask.BackgroundTask" %>
<%@ page import="com.liferay.portal.kernel.util.HtmlUtil" %>
<%@ page import="java.text.SimpleDateFormat" %>
<%@include file="init.jsp" %>
<%
  BackgroundTask latestTask = (BackgroundTask) request.getAttribute("latestTask");
  boolean running = (boolean) request.getAttribute("running");

  SimpleDateFormat dateFormat = new SimpleDateFormat("d.M.yyyy HH:mm");
  dateFormat.setTimeZone(themeDisplay.getTimeZone());
%>

<portlet:actionURL name="startSync" var="startSyncURL"/>
<portlet:renderURL var="viewURL"/>

<div class="container bg-white mt-4 p-5">
  <liferay-ui:error key="contenttype.sync.error" message="contenttype.sync.error"/>

  <h2>
    <liferay-ui:message key="contenttype.page.title"/>
  </h2>
  <p>
    <liferay-ui:message key="contenttype.page.description"/>
  </p>

  <form action="<%=startSyncURL%>" method="post">
    <button class="btn btn-primary" type="submit" <%=running ? "disabled" : ""%>>
      <liferay-ui:message key="contenttype.sync.button"/>
    </button>
  </form>

  <% if (latestTask != null) { %>
  <h3 class="mt-4">
    <liferay-ui:message key="contenttype.sync.latest"/>
  </h3>
  <p>
    <%=dateFormat.format(latestTask.getCreateDate())%>:
    <strong><liferay-ui:message key="<%=latestTask.getStatusLabel()%>"/></strong>
  </p>
  <% if (running) { %>
  <a class="btn btn-secondary btn-sm" href="<%=viewURL%>"><liferay-ui:message key="contenttype.sync.refresh"/></a>
  <% } else if (latestTask.getStatusMessage() != null) { %>
  <p><%=HtmlUtil.escape(latestTask.getStatusMessage())%></p>
  <% } %>
  <% } %>
</div>
