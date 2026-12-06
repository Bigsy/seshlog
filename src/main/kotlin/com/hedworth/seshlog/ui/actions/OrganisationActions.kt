package com.hedworth.seshlog.ui.actions

import com.hedworth.seshlog.model.Session
import com.hedworth.seshlog.settings.SessionOrganisation
import com.hedworth.seshlog.ui.SeshlogDataKeys
import com.intellij.icons.AllIcons
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages

class PinSessionAction : SessionAction("Pin / Unpin") {
    override fun perform(project: Project, session: Session) {
        SessionOrganisation.getInstance().edit(session.id) { it.pinned = !it.pinned }
    }
}

class RenameSessionAction : SessionAction("Rename Locally…") {
    override fun perform(project: Project, session: Session) {
        val organisation = SessionOrganisation.getInstance()
        val title = Messages.showInputDialog(project, "Local title (leave blank to use the provider title):", "Rename Session", null,
            organisation.metadata(session.id).title, null) ?: return
        organisation.edit(session.id) { it.title = title.trim() }
    }
}

class HideSessionAction : SessionAction("Hide Session", "Hide the selected session from Seshlog", AllIcons.General.Remove) {
    override fun getActionUpdateThread() = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val session = if (e.isFromActionToolbar) e.getData(SeshlogDataKeys.SESSION) else sessionFrom(e)
        e.presentation.isEnabled = session != null && e.project != null
        e.presentation.isVisible = e.isFromActionToolbar || e.presentation.isEnabled
        val hidden = session != null && SessionOrganisation.getInstance().metadata(session.id).hidden
        e.presentation.text = if (hidden) "Unhide Session" else "Hide Session"
        e.presentation.description = if (hidden) "Return the selected session to the Seshlog list"
            else "Hide the selected session from Seshlog"
        e.presentation.icon = if (hidden) AllIcons.Actions.Show else AllIcons.General.Remove
    }

    override fun perform(project: Project, session: Session) {
        val organisation = SessionOrganisation.getInstance()
        val hide = !organisation.metadata(session.id).hidden
        organisation.edit(session.id) { it.hidden = hide }
        if (!hide) return

        val notification = NotificationGroupManager.getInstance().getNotificationGroup("Seshlog")
            .createNotification("Session hidden", "Find it again under Filters → Show hidden.", NotificationType.INFORMATION)
        notification.addAction(NotificationAction.createSimpleExpiring("Undo") {
            if (organisation.metadata(session.id).hidden) {
                organisation.edit(session.id) { it.hidden = false }
            }
        })
        notification.notify(project)
    }
}
