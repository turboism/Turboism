"""Starter full-lifecycle Turboism Python plugin."""

from __future__ import annotations

from turboism.action import ActionRegistry
from turboism.cubism.id import ParameterId
from turboism.plugin import PluginContext


class StarterPlugin:
    """Registers a sample action that nudges ParamAngleX on the active model."""

    def __init__(self) -> None:
        self.ctx: PluginContext | None = None
        self.registration = None

    def init(self, ctx: PluginContext) -> None:
        self.ctx = ctx
        ctx.logger().info("StarterPlugin initialized")

    def enable(self) -> None:
        if self.ctx is None:
            return
        ctx = self.ctx

        def bump_angle(_action_context) -> None:
            model = ctx.cubism().model().active()
            if model is None:
                return
            parameter = model.parameters().find_by_id(ParameterId("ParamAngleX"))
            if parameter is not None:
                parameter.set_value(parameter.get_value() + 5.0)

        self.registration = ctx.actions().register(
            "com.example.my-python-plugin.bump-angle",
            ActionRegistry.Action.of("com.example.my-python-plugin.bump-angle", "Bump Angle X (+5)", bump_angle),
        )

    def disable(self) -> None:
        if self.registration is not None:
            self.registration.close()
            self.registration = None

    def shutdown(self) -> None:
        self.disable()
        self.ctx = None
