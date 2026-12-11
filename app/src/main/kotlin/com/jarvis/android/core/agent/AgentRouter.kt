            Regex("""\b(bater[ií]a|nivel de carga|carga)\b""").containsMatchIn(t) ->
                tools.execute(ToolCall("get_battery", emptyMap()))
