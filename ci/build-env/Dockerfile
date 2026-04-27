# Use Eclipse Temurin for a reliable JDK 17 base
FROM eclipse-temurin:17-jdk-focal

# Set environment variables
ENV ANDROID_SDK_TOOLS="14742923"
ENV ANDROID_HOME="/opt/android-sdk"
ENV PATH="$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools"

# Install dependencies
RUN apt-get update && apt-get install -y wget tar unzip git && rm -rf /var/lib/apt/lists/*

# Download and install Android Command Line Tools
RUN mkdir -p $ANDROID_HOME/cmdline-tools && \
    wget --quiet https://dl.google.com/android/repository/commandlinetools-linux-${ANDROID_SDK_TOOLS}_latest.zip -O android-sdk.zip && \
    unzip -q android-sdk.zip -d $ANDROID_HOME/cmdline-tools && \
    mv $ANDROID_HOME/cmdline-tools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest && \
    rm android-sdk.zip

# Accept licenses and install platform tools / SDKs
# Note: We install API 36 as used in your project
RUN yes | sdkmanager --licenses && \
    sdkmanager "platforms;android-36" "build-tools;36.0.0" "platform-tools"

WORKDIR /project
