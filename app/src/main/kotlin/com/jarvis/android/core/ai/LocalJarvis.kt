        val addressBlock = settings.addressAs
            .takeIf { it.isNotBlank() }
            ?.let { "\nEl usuario prefiere que lo llames «$it» cuando sea natural." }
            .orEmpty()
        val system = settings.systemPrompt + addressBlock + memoryBlock
