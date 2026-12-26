import importlib.util
from pathlib import Path
import unittest


def load(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(f"{name}.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


design = load("verify_design_rules")
facts = load("verify_public_facts")
text = load("verify_agent_text")
FOOD = "features/nutrition/WaterSection.kt"


class DesignRulesTest(unittest.TestCase):
    def rules(self, code, path=FOOD):
        return {name for name, _, _ in design.found(path, code)}

    def test_each_rule_catches_what_it_is_for(self):
        for rule, code in {
            "template-without-sets": "vm.commands.saveRoutine(workout.name, workout.exercises.map { it.exerciseId })",
            "boxed-control": "OutlinedCard(Modifier) { }",
            "boxed-set": "InputField(weight, onWeight)",
            "outline": "Box(Modifier.border(1.dp, OF.line))",
            "hex-colour": "val blue = Color(0xFF3982FF)",
            "raw-duration": "animateTo(1f, tween(durationMillis = 400))",
            "raw-vibration": "haptics.performHapticFeedback(HapticFeedbackType.LongPress)",
            "capitals": "Text(title.uppercase())",
            "food-without-undo": "vm.commands.logFood(serving, today, meal)",
            "loud-message": "Snackbar(shape = shape) { Text(message) }",
            "numeric-date": 'DateTimeFormatter.ofPattern("dd/MM/yyyy")',
            "praise-or-scolding": 'Text("Great job, $name")',
            "machinery-words": 'Text("The API key was rejected")',
        }.items():
            with self.subTest(rule=rule):
                self.assertEqual({rule}, self.rules(code, "features/workout/edit/EditedSetRow.kt" if rule == "boxed-set" else FOOD))
        self.assertEqual(set(design.RULES), set(design.RULES) & {
            "template-without-sets", "boxed-control", "boxed-set", "outline", "hex-colour", "raw-duration", "raw-vibration", "capitals", "food-without-undo", "loud-message", "numeric-date",
            "praise-or-scolding", "machinery-words"}, "a new rule needs an example here")

    def test_what_the_app_does_today_is_allowed(self):
        for code in ('// OutlinedCard(Modifier)\nval tag = "Color(0xFF000000)"', "tween(AppMotion.State, easing = AppMotion.EaseOut)", "tween(0)",
                     'ofPattern("EEE d MMM")', 'ofPattern("HH:mm")', 'ofPattern("MMMM yyyy")', "name.replaceFirstChar { it.uppercase() }",
                     'Text("The key didn’t work")', 'testTag("provider")', "actions.logWithUndo(servings, date, meal)"):
            with self.subTest(code=code):
                self.assertEqual(set(), self.rules(code))
        self.assertEqual(set(), self.rules('Text("Choose a provider")', "features/assist/ConnectAi.kt"))

    def test_code_in_a_template_is_code_and_its_words_are_words(self):
        code, strings = design.split('Text("a ${if (x) "b c" else tween(300)} d")\n/* one\ntwo */ val y = \'"\'')
        self.assertIn("tween(300)", code)
        self.assertEqual([(1, "a {} d"), (1, "b c")], strings)
        self.assertEqual(2, code.count("\n"))

    def test_old_exceptions_may_only_shrink(self):
        old = {"outline": {FOOD: 1}}
        one, two = "Modifier.border(a)", "Modifier.border(a).border(b)"
        self.assertEqual([], design.check({FOOD: one}, old)[0])
        self.assertEqual(1, len(design.check({FOOD: two}, old)[0]))
        self.assertEqual({}, design.check({FOOD: ""}, old)[1]["outline"])


class AgentTextTest(unittest.TestCase):
    def test_names_are_told_from_ordinary_code(self):
        self.assertEqual(["AppMotion.State", "features/ui/", "DESIGN.md", "SetRow"],
                         text.tokens("`AppMotion.State` `features/ui/` `DESIGN.md` `SetRow` `+2.5` `--lower` `kcal`"))

    def test_only_words_on_the_page_are_counted(self):
        self.assertEqual(3, facts.page_words("<head>no</head><body><style>a b</style><h1>One&nbsp;two</h1><p>three</p>"))


class RepositoryTest(unittest.TestCase):
    def test_every_quick_check_passes(self):
        self.assertEqual(0, load("check").main())


if __name__ == "__main__":
    unittest.main()
