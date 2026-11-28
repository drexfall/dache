package dev.dache.plugin.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A kind of problem worth a notification, which users turn on and off per profile and which Android lists as its
 * own notification category. [id] is unique within the manifest and stays stable across versions, since users'
 * choices are stored under it. [label] names the event, e.g. "Deploy failed": it labels the switch and heads each
 * notification. [description] says when it fires.
 *
 * An alert fires for every resource of [kind] whose status is one of [statuses]: a site's latest deploy
 * (`DeployStatus`), a workflow's latest CI run (`DeployStatus`), a monitor (`MonitorStatus`), a server
 * (`ServerStatus`), a service resource (`ServiceStatus`, limited to [service] when given), or any of a domain's
 * certificates (`CertificateStatus`).
 *
 * [default] is whether it is on before the user chooses; noisy events such as a server being switched off on
 * purpose should be off. [importance] is how loudly it notifies.
 */
@Serializable
data class AlertSpec(
    val id: String,
    val label: String,
    val description: String? = null,
    val kind: String,
    val service: String? = null,
    val statuses: List<String>,
    val default: Boolean = true,
    val importance: AlertImportanceSpec = AlertImportanceSpec.DEFAULT,
)

@Serializable
enum class AlertImportanceSpec {
    /** Sounds and peeks onto the screen: something is down now. */
    @SerialName("high")
    HIGH,

    @SerialName("default")
    DEFAULT,

    /** Silent; shows in the shade only. */
    @SerialName("low")
    LOW,
}
