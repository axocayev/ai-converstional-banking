FROM gradle:8.14.3-jdk21
RUN --mount=type=cache,id=minibank-gradle-build,target=/home/gradle/.gradle,sharing=locked j=$(find /home/gradle/.gradle -name 'langgraph4j-core-1.8.12.jar' | head -1); javap -classpath "$j" org.bsc.langgraph4j.state.AgentState org.bsc.langgraph4j.StateGraph 'org.bsc.langgraph4j.CompileConfig$Builder' org.bsc.langgraph4j.CompiledGraph
