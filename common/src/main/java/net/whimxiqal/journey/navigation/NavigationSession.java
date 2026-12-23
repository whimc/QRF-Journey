package net.whimxiqal.journey.navigation;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.JourneyAgent;
import net.whimxiqal.journey.math.Vector;
import net.whimxiqal.journey.navigation.option.NavigatorOptionValues;
import net.whimxiqal.journey.search.ModeType;
import net.whimxiqal.journey.search.RegionGoal;
import net.whimxiqal.journey.search.SearchStep;
import org.jetbrains.annotations.Nullable;

public class NavigationSession implements NavigationProgress {

  private static final int DISTANCE_REQUIRED_TO_COMPLETE_SQUARED = 4;
  /** How many upcoming steps to scan when the player jumps ahead along the path. */
  private static final int NAVIGATION_LOOKAHEAD = 512;
  private final JourneyAgent agent;
  private final RegionGoal region;
  private final List<? extends SearchStep> steps;
  private final NavigatorOptionValues optionValues;
  private final CompletableFuture<NavigationResult> resultFuture;
  private NavigationStep currentNavigationStep;
  private int currentStepIndex = 0;
  private int nextTunnel;
  private boolean inScene;
  private double currentStepProgress = 0;

  public NavigationSession(JourneyAgent agent, List<? extends SearchStep> steps, NavigatorOptionValues optionValues) {
    this(agent, steps, optionValues, null);
  }

  NavigationSession(JourneyAgent agent, List<? extends SearchStep> steps, NavigatorOptionValues optionValues,
                    @Nullable RegionGoal region) {
    this.agent = agent;
    this.region = region;
    if (steps.isEmpty()) {
      throw new IllegalArgumentException("Steps may not be empty");
    }
    this.steps = steps;
    this.nextTunnel = findTunnel(1);
    this.optionValues = optionValues;
    this.resultFuture = new CompletableFuture<>();
  }

  private void finish() {
    Component message = optionValues.value(NavigationManager.COMPLETION_MESSAGE_OPTION);
    if (Component.IS_NOT_EMPTY.test(message)) {
      agent.audience().sendMessage(message);
    }
    Component title = optionValues.value(NavigationManager.COMPLETION_TITLE_OPTION);
    Component subtitle = optionValues.value(NavigationManager.COMPLETION_SUBTITLE_OPTION);
    if (Component.IS_NOT_EMPTY.test(title) || Component.IS_NOT_EMPTY.test(subtitle)) {
      agent.audience().showTitle(Title.title(title, subtitle));
    }
    resultFuture.complete(NavigationResult.COMPLETED);
  }

  private int findTunnel(int from) {
    for (int i = from; i < steps.size(); i++) {
      if (steps.get(i).mode() == ModeType.TUNNEL
          || steps.get(i - 1).location().domain() != steps.get(i).location().domain()) {
        return i;
      }
    }
    return steps.size();
  }

  private boolean landed(Cell location) {
    SearchStep step = steps.get(nextTunnel);
    return step instanceof TunnelStep tunnel ? tunnel.arrived(location)
        : location.domain() == step.location().domain() && location.distanceToSquared(step.location()) <= 1;
  }

  private void advanceTo(int index) {
    currentStepIndex = index;
    currentStepProgress = 0;
    currentNavigationStep = null;
    steps.get(index).prompt();
  }

  boolean inScene() {
    return inScene;
  }

  public boolean visit(Cell location) {
    if (nextTunnel < steps.size() && steps.get(nextTunnel) instanceof TunnelStep tunnel
        && tunnel.inScene(location)) {
      // The first teleport can remain in the origin world. Do not project a jump down
      // the shaft onto the approach, repeat the entry prompt or complete a broad goal.
      inScene = true;
      return false;
    }
    boolean atLanding = nextTunnel < steps.size() && landed(location);
    if (inScene && !atLanding) {
      return false;
    }
    inScene = false;
    if (region != null ? region.contains(location)
        : destination().domain() == location.domain()
            && destination().distanceToSquared(location) < DISTANCE_REQUIRED_TO_COMPLETE_SQUARED) {
      // We have reached our destination for the given path
      finish();
      return true;
    }

    // A teleport can fire before the final approach block was ever sampled.
    if (atLanding) {
      if (nextTunnel == steps.size() - 1) {
        return false; // Still outside the final arrival area.
      }
      int afterLanding = nextTunnel + 1;
      nextTunnel = findTunnel(afterLanding);
      advanceTo(afterLanding);
    }

    int originalStepIndex = currentStepIndex;
    double originalStepProgress = currentStepProgress;
    Vector vector = new Vector(location.blockX(), location.blockY(), location.blockZ());
    do {
      if (currentNavigationStep == null) {
        SearchStep previousStep = steps.get(Math.max(0, currentStepIndex - 1));
        SearchStep curStep = steps.get(currentStepIndex);
        if (currentStepIndex == nextTunnel) {
          break; // Wait for the actual landing. Never project progress through a teleport.
        }
        currentNavigationStep = new NavigationStep(previousStep.location(), curStep.location());
      }

      if (currentNavigationStep.domain() != location.domain()) {
        break;
      }
      // Check progress along current step
      if (currentNavigationStep.length() == 0 || currentNavigationStep.destination().equals(location)) {
        currentStepProgress = 1;
      } else {
        Vector relative = vector.subtract(currentNavigationStep.startVector());
        double progress = relative.projectionOnto(currentNavigationStep.path()) / currentNavigationStep.length();
        currentStepProgress = Math.min(1, Math.max(currentStepProgress, progress));
      }

      if (currentStepProgress < 1) {
        // Not done traversing current step
        break;
      }
      // done with navigation step
      if (currentStepIndex >= steps.size() - 1) {
        // done with all steps, wait for them to visit the actual destination
        return false;
      }
      // move on to next step
      advanceTo(currentStepIndex + 1);
    } while (true);

    if (originalStepIndex == currentStepIndex && originalStepProgress == currentStepProgress) {
      // we haven't made any progress this step, so let's try the more calculation-intensive
      // block-by-block search to see if the player has walked into a future location
      for (int i = currentStepIndex + 1; i < Math.min(nextTunnel, currentStepIndex + NAVIGATION_LOOKAHEAD); i++) {
        if (location.equals(steps.get(i).location())) {
          advanceTo(Math.min(steps.size() - 1, i + 1));
          break;
        }
      }
    }
    return false;
  }

  @Override
  public List<? extends SearchStep> steps() {
    return steps;
  }

  @Override
  public int currentStepIndex() {
    return currentStepIndex;
  }

  @Override
  public double currentStepProgress() {
    return currentStepProgress;
  }

  public Cell destination() {
    return steps.get(steps.size() - 1).location();
  }

  public CompletableFuture<NavigationResult> resultFuture() {
    return resultFuture;
  }

}
