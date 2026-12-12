package io.hecate.auth.view

import io.hecate.auth.database.element.DateInstant

interface GenericDateTimeFieldView: GenericFieldView {
    var activation: Boolean
    var dateTime: DateInstant
}