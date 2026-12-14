// Expose fixed-step hooks without a renderer or a DOM dependency. Persist
// extension data as JSON on world.components or on individual instances.
export class Extensions {
  constructor() {
    this.definitions = new Map()
    this.models = new Map()
    this.tools = new Map()
  }
  register(id, definition) {
    if (this.definitions.has(id)) throw Error('Повторная регистрация ' + id)
    this.definitions.set(id, definition)
    for (const [k, make] of Object.entries(definition.models || {})) this.models.set(k, make)
    for (const [k, action] of Object.entries(definition.tools || {})) this.tools.set(k, action)
    return this
  }
  emit(hook, game, payload) {
    for (const handlers of this.definitions.values()) handlers[hook]?.(game, payload)
  }
}
