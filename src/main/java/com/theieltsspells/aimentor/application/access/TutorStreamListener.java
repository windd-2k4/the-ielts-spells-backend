package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.shared.ai.*;
import java.util.UUID;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.Source;

public interface TutorStreamListener extends AiTextStream {
    void started(UUID usageRequestId,Source source,AiProvider provider,String model);
}
