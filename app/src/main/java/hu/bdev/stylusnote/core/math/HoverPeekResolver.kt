package hu.bdev.stylusnote.core.math

import hu.bdev.stylusnote.domain.model.ObjectAttachmentGeometry
import hu.bdev.stylusnote.domain.model.PageObject

/**
 * Result of resolving what collapsible or miniature object sits beneath the hovering stylus tip.
 */
sealed interface HoverPeekTarget {
    val objectId: String
    val anchorBoundsPt: DocRect

    data class CalloutPeek(
        val callout: PageObject.InkCalloutObject
    ) : HoverPeekTarget {
        override val objectId: String get() = callout.id
        override val anchorBoundsPt: DocRect get() = callout.bounds
    }

    data class ClozePeek(
        val clozeTape: PageObject.ClozeTapeObject
    ) : HoverPeekTarget {
        override val objectId: String get() = clozeTape.id
        override val anchorBoundsPt: DocRect get() = clozeTape.bounds
    }

    data class ImagePeek(
        val image: PageObject.ImageObject
    ) : HoverPeekTarget {
        override val objectId: String get() = image.id
        override val anchorBoundsPt: DocRect get() = image.bounds
    }
}

/**
 * Pure-Kotlin hit-tester selecting the highest-zOrder peekable object under hovering stylus
 * coordinates `(docXPt, docYPt)`.
 */
object HoverPeekResolver {
    fun resolveTargetAt(
        docXPt: Float,
        docYPt: Float,
        pageObjects: Collection<PageObject>,
        revealedClozeTapeIds: Set<String> = emptySet()
    ): HoverPeekTarget? {
        if (pageObjects.isEmpty()) return null
        var bestTarget: HoverPeekTarget? = null
        var bestPriority = -1
        var bestZOrder = Long.MIN_VALUE

        for (obj in pageObjects) {
            val candidate: Pair<HoverPeekTarget, Int>? = when (obj) {
                is PageObject.InkCalloutObject -> {
                    if (obj.bounds.inflate(8f).contains(docXPt, docYPt)) {
                        HoverPeekTarget.CalloutPeek(obj) to 3
                    } else null
                }
                is PageObject.ClozeTapeObject -> {
                    val inside = ObjectAttachmentGeometry.containsPointInRotatedRect(
                        xPt = docXPt,
                        yPt = docYPt,
                        bounds = obj.bounds,
                        rotationRadians = obj.rotationRadians,
                        marginPt = 4f
                    )
                    if (inside && obj.id !in revealedClozeTapeIds) {
                        HoverPeekTarget.ClozePeek(obj) to 2
                    } else null
                }
                is PageObject.ImageObject -> {
                    val inside = ObjectAttachmentGeometry.containsPointInRotatedRect(
                        xPt = docXPt,
                        yPt = docYPt,
                        bounds = obj.bounds,
                        rotationRadians = obj.rotationRadians,
                        marginPt = 2f
                    )
                    if (inside) {
                        HoverPeekTarget.ImagePeek(obj) to 1
                    } else null
                }
                else -> null
            }
            if (candidate == null) continue

            val (target, priority) = candidate
            if (priority > bestPriority || (priority == bestPriority && obj.zOrder > bestZOrder)) {
                bestTarget = target
                bestPriority = priority
                bestZOrder = obj.zOrder
            }
        }
        return bestTarget
    }
}
