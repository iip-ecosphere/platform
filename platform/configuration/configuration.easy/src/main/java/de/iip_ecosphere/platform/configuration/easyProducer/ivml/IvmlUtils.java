/**
 * ******************************************************************************
 * Copyright (c) {2022} The original author or authors
 *
 * All rights reserved. This program and the accompanying materials are made 
 * available under the terms of the Eclipse Public License 2.0 which is available 
 * at http://www.eclipse.org/legal/epl-2.0, or the Apache License, Version 2.0
 * which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: Apache-2.0 OR EPL-2.0
 ********************************************************************************/

package de.iip_ecosphere.platform.configuration.easyProducer.ivml;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Predicate;

import de.iip_ecosphere.platform.configuration.easyProducer.ModelInfo;
import de.iip_ecosphere.platform.configuration.easyProducer.ivml.IvmlGraphMapper.IvmlGraphNode;
import de.iip_ecosphere.platform.support.aas.LangString;
import de.iip_ecosphere.platform.support.function.ExecutionConsumer;
import net.ssehub.easy.basics.messages.Status;
import net.ssehub.easy.reasoning.core.reasoner.Message;
import net.ssehub.easy.reasoning.core.reasoner.ReasoningResult;
import net.ssehub.easy.varModel.confModel.ConfigurationException;
import net.ssehub.easy.varModel.confModel.IConfigurationElement;
import net.ssehub.easy.varModel.confModel.IDecisionVariable;
import net.ssehub.easy.varModel.cst.AttributeVariable;
import net.ssehub.easy.varModel.cst.CompoundAccess;
import net.ssehub.easy.varModel.cst.ConstantValue;
import net.ssehub.easy.varModel.cst.ConstraintSyntaxTree;
import net.ssehub.easy.varModel.cst.ContainerOperationCall;
import net.ssehub.easy.varModel.cst.Let;
import net.ssehub.easy.varModel.model.AbstractProjectVisitor;
import net.ssehub.easy.varModel.model.AbstractVariable;
import net.ssehub.easy.varModel.model.Attribute;
import net.ssehub.easy.varModel.model.AttributeAssignment;
import net.ssehub.easy.varModel.model.Comment;
import net.ssehub.easy.varModel.model.CompoundAccessStatement;
import net.ssehub.easy.varModel.model.Constraint;
import net.ssehub.easy.varModel.model.ContainableModelElement;
import net.ssehub.easy.varModel.model.DecisionVariableDeclaration;
import net.ssehub.easy.varModel.model.FreezeBlock;
import net.ssehub.easy.varModel.model.IFreezable;
import net.ssehub.easy.varModel.model.ModelQuery;
import net.ssehub.easy.varModel.model.ModelQueryException;
import net.ssehub.easy.varModel.model.OperationDefinition;
import net.ssehub.easy.varModel.model.PartialEvaluationBlock;
import net.ssehub.easy.varModel.model.Project;
import net.ssehub.easy.varModel.model.ProjectImport;
import net.ssehub.easy.varModel.model.ProjectInterface;
import net.ssehub.easy.varModel.model.datatypes.Compound;
import net.ssehub.easy.varModel.model.datatypes.DerivedDatatype;
import net.ssehub.easy.varModel.model.datatypes.Enum;
import net.ssehub.easy.varModel.model.datatypes.EnumLiteral;
import net.ssehub.easy.varModel.model.datatypes.IDatatype;
import net.ssehub.easy.varModel.model.datatypes.OrderedEnum;
import net.ssehub.easy.varModel.model.datatypes.Reference;
import net.ssehub.easy.varModel.model.datatypes.Sequence;
import net.ssehub.easy.varModel.model.datatypes.TypeQueries;
import net.ssehub.easy.varModel.model.filter.AbstractVariableInConstraintFinder;
import net.ssehub.easy.varModel.model.filter.FilterType;
import net.ssehub.easy.varModel.model.values.BooleanValue;
import net.ssehub.easy.varModel.model.values.CompoundValue;
import net.ssehub.easy.varModel.model.values.ContainerValue;
import net.ssehub.easy.varModel.model.values.EnumValue;
import net.ssehub.easy.varModel.model.values.IntValue;
import net.ssehub.easy.varModel.model.values.RealValue;
import net.ssehub.easy.varModel.model.values.ReferenceValue;
import net.ssehub.easy.varModel.model.values.StringValue;
import net.ssehub.easy.varModel.model.values.Value;

/**
 * Utilities to access IVML/configuration values.
 * 
 * @author Holger Eichelberger, SSE
 */
public class IvmlUtils {

    /**
     * Returns whether the given {@code var} is of compound type with name {@code typeName}.
     * 
     * @param var the variable
     * @param typeName the type name of the compound
     * @return {@code true} if {@code var} is of a compound type with {@code typeName}, {@code false} else
     * @see #isOfCompoundType(AbstractVariable, String)
     */
    public static boolean isOfCompoundType(IDecisionVariable var, String typeName) {
        return isOfCompoundType(var.getDeclaration(), typeName);
    }

    /**
     * Returns whether the given {@code var} is of compound type with name {@code typeName}.
     * 
     * @param var the variable
     * @param typeName the type name of the compound
     * @return {@code true} if {@code var} is of a compound type with {@code typeName}, {@code false} else
     * @see #isOfCompoundType(IDatatype, String)
     */
    public static boolean isOfCompoundType(AbstractVariable var, String typeName) {
        return isOfCompoundType(var.getType(), typeName);
    }

    /**
     * Returns whether the given {@code type} is of compound type with name {@code typeName}.
     * 
     * @param type the type
     * @param typeName the type name of the compound
     * @return {@code true} if {@code var} is of a compound type with {@code typeName}, {@code false} else
     */
    public static boolean isOfCompoundType(IDatatype type, String typeName) {
        return TypeQueries.isCompound(type) && typeName.equals(type.getName());
    }

    /**
     * Returns a nested variable, returning <b>null</b> if {@code var} is null.
     * 
     * @param var the variable
     * @param nested the name of the nested variable
     * @return the nested variable or <b>null</b>
     */
    public static IDecisionVariable getNestedSafe(IDecisionVariable var, String nested) {
        return null == var ? null : var.getNestedElement(nested);
    }
    
    /**
     * Returns a string value from the given {@code var}.
     * 
     * @param var the variable (may be <b>null</b>)
     * @param deflt the default value to return if no value can be obtained
     * @return the value or {@code deflt}
     */
    public static String getStringValue(IDecisionVariable var, String deflt) {
        String result;
        if (var == null) {
            result = deflt;
        } else {
            Value val = var.getValue();
            if (!(val instanceof StringValue)) {
                result = deflt;
            } else {
                result = ((StringValue) val).getValue();
            }
        }
        return result;
    }

    /**
     * Returns a string value of the {@code nested} field of {@code var}.
     * 
     * @param var the variable (may be <b>null</b>)
     * @param nested the nested field to take the value from
     * @param deflt the default value to return if no value can be obtained
     * @return the value or {@code deflt}
     */
    public static String getStringValue(IDecisionVariable var, String nested, String deflt) {
        return getStringValue(null == var ? null : var.getNestedElement(nested), deflt);
    }

    /**
     * Returns an int value of the {@code nested} field of {@code var}.
     * 
     * @param var the variable (may be <b>null</b>)
     * @param nested the nested field to take the value from
     * @param deflt the default value to return if no value can be obtained
     * @return the value or {@code deflt}
     */
    public static int getIntValue(IDecisionVariable var, String nested, int deflt) {
        return getIntValue(null == var ? null : var.getNestedElement(nested), deflt);
    }

    /**
     * Returns a Boolean value of the {@code nested} field of {@code var}.
     * 
     * @param var the variable (may be <b>null</b>)
     * @param nested the nested field to take the value from
     * @param deflt the default value to return if no value can be obtained
     * @return the value or {@code deflt}
     */
    public static boolean getBooleanValue(IDecisionVariable var, String nested, boolean deflt) {
        return getBooleanValue(null == var ? null : var.getNestedElement(nested), deflt);
    }

    /**
     * Returns an enum value from the given {@code var}.
     * 
     * @param var the variable (may be <b>null</b>)
     * @return the value or <b>null</b>
     */
    public static EnumValue getEnumValue(IDecisionVariable var) {
        EnumValue result = null;
        if (var != null) {
            Value val = var.getValue();
            if (val instanceof EnumValue) {
                result = (EnumValue) val;
            }
        }
        return result;
    }

    /**
     * Returns the name of an enum value's literal from the given {@code var}.
     * 
     * @param var the variable (may be <b>null</b>)
     * @return the literal name or <b>null</b>
     */
    public static String getEnumValueName(IDecisionVariable var) {
        String result = null;
        EnumValue val = getEnumValue(var);
        if (val != null) {
            result = val.getValue().getName();
        }
        return result;
    }

    /**
     * Turns an enum value to its name.
     * 
     * @param value the value, may be <b>null</b>
     * @param deflt the default value to return if no value can be obtained
     * @return the name of the enum literal or {@code deflt}
     */
    public static String toName(EnumValue value, String deflt) {
        String result;
        if (null == value) {
            result = deflt;
        } else {
            result = value.getValue().getName();
        }
        return result;
    }

    /**
     * Returns an integer value from the given {@code var}.
     * 
     * @param var the variable (may be <b>null</b>)
     * @param deflt the default value to return if no value can be obtained
     * @return the value or {@code deflt}
     */
    public static int getIntValue(IDecisionVariable var, int deflt) {
        int result;
        if (var == null) {
            result = deflt;
        } else {
            Value val = var.getValue();
            if (!(val instanceof IntValue)) {
                result = deflt;
            } else {
                result = ((IntValue) val).getValue();
            }
        }
        return result;
    }

    /**
     * Returns a Boolean value from the given {@code var}.
     * 
     * @param var the variable (may be <b>null</b>)
     * @param deflt the default value to return if no value can be obtained
     * @return the value or {@code deflt}
     */
    public static boolean getBooleanValue(IDecisionVariable var, boolean deflt) {
        boolean result;
        if (var == null) {
            result = deflt;
        } else {
            Value val = var.getValue();
            if (!(val instanceof BooleanValue)) {
                result = deflt;
            } else {
                result = ((BooleanValue) val).getValue();
            }
        }
        return result;
    }
    
    /**
     * Returns a Real/Double value from the given {@code var}.
     * 
     * @param var the variable (may be <b>null</b>)
     * @param deflt the default value to return if no value can be obtained
     * @return the value or {@code deflt}
     */
    public static double getRealValue(IDecisionVariable var, double deflt) {
        double result;
        if (var == null) {
            result = deflt;
        } else {
            Value val = var.getValue();
            if (!(val instanceof RealValue)) {
                result = deflt;
            } else {
                result = ((RealValue) val).getValue();
            }
        }
        return result;
    }    

    /**
     * Returns the name of {@code var} taking <b>null</b> into account.
     * 
     * @param var the variable
     * @param dflt the default if {@code var} is <b>null</b>
     * @return the name or {@code dflt}
     */
    public static String getVarNameSafe(AbstractVariable var, String dflt) {
        return null == var ? dflt : var.getName();
    }

    /**
     * Returns the constant value of {@code cst} if {@code cst} is a constant expression.
     * 
     * @param cst the constraint syntax tree
     * @return the constant value or <b>null</b>
     */
    public static Value getConstValue(ConstraintSyntaxTree cst) {
        Value result = null;
        if (cst instanceof ConstantValue) {
            result = ((ConstantValue) cst).getConstantValue();
        }
        return result;
    }

    /**
     * Returns the constant int value of {@code cst} if {@code cst} is a constant int expression.
     * 
     * @param cst the constraint syntax tree
     * @param dflt the default value if {@code cst} is not a constant int expression
     * @return the constant value or {@code dflt}
     */
    public static int getIntValue(ConstraintSyntaxTree cst, int dflt) {
        int result = dflt;
        Value val = getConstValue(cst);
        if (val instanceof IntValue) {
            result = ((IntValue) val).getValue().intValue();
        }
        return result;
    }
    
    /**
     * Analyzes/prints the relevant information from reasoning messages.
     * 
     * @param res the reasoning result to print
     * @param emitWarnings shall warnings be emitted
     * @param emitMessages shall messages be emitted
     * @return {@code true} for conflict, {@code false} for ok
     */
    public static boolean analyzeReasoningResult(ReasoningResult res, boolean emitWarnings, boolean emitMessages) {
        boolean hasConflict = true;
        if (null != res) {
            hasConflict = res.hasConflict();
            int errorCount = 0;
            int templateErrorCount = 0;
            for (int m = 0; m < res.getMessageCount(); m++) {
                Message msg = res.getMessage(m);
                Status status = msg.getStatus();
                boolean emit = true;
                if (status == Status.ERROR) {
                    errorCount++;
                    boolean addressesTemplate = msg.getConflictProjects()
                        .stream()
                        .anyMatch(p -> isTemplate(p));
                    if (!addressesTemplate) {
                        for (Set<IDecisionVariable> s : msg.getProblemVariables()) {
                            for (IDecisionVariable v: s) {
                                addressesTemplate |= isInTemplate(v);
                            }
                        }
                    }
                    if (addressesTemplate) {
                        templateErrorCount++;
                        emit = false;
                    }
                } else if (status == Status.WARNING) {
                    emit = emitWarnings;
                }
                if (emit && emitMessages) {
                    System.out.println(msg.getDescription());
                    if (!msg.getConflictComments().isEmpty()) {
                        System.out.println(msg.getConflictComments());
                    }
                    if (!msg.getConflictSuggestions().isEmpty()) {
                        System.out.println(msg.getConflictSuggestions());
                    }
                }
            }
            if (templateErrorCount > 0 && templateErrorCount == errorCount) {
                hasConflict = false; // ignore if we have only template errors
            }
        } // else see init
        return hasConflict;
    }    

    /**
     * Analyzes the given reasoning result for template completion.
     * 
     * @param res the reasoning result
     * @param varName the variable representing the application
     * @return the names of the open variables
     */
    public static Set<String> analyzeForTemplate(ReasoningResult res, String varName) {
        Set<String> openVars = new HashSet<>();
        for (int m = 0; m < res.getMessageCount(); m++) {
            Message msg = res.getMessage(m);
            Status status = msg.getStatus();
            if (status == Status.ERROR) {
                for (Set<IDecisionVariable> s : msg.getProblemVariables()) {
                    for (IDecisionVariable v: s) {
                        if (isInTemplate(v)) {
                            String name = v.getQualifiedName();
                            Project project = getProject(v);
                            if (project != null) {
                                String prefix = project.getName() + "::";
                                if (name.startsWith(prefix)) {
                                    name = name.substring(prefix.length());
                                }
                            }
                            openVars.add(name.replace("::", "."));
                        }
                    }
                }
            } 
        }
        return openVars;
    }  
    
    /**
     * Dereferences {@code var}.
     * 
     * @param var the variable to dereference
     * @return the dereferenced variable
     */
    public static IDecisionVariable dereference(IDecisionVariable var) {
        return net.ssehub.easy.varModel.confModel.Configuration.dereference(var);
    }
    
    /**
     * Returns all templates in the related projects of {@code root}.
     * 
     * @param root the root project to start searching
     * @return the templates, may be empty
     */
    public static List<AbstractVariable> findTemplates(Project root) {
        List<AbstractVariable> result = new ArrayList<>();
        Set<Project> projects = new HashSet<>();
        collectImports(root, projects);
        for (Project p: projects) {
            for (int e = 0; e < p.getElementCount(); e++) {
                ContainableModelElement elt = p.getElement(e);
                if (elt instanceof AbstractVariable) {
                    AbstractVariable var = ((AbstractVariable) elt);
                    if (isTemplate(var)) {
                        result.add(var);
                    }
                }
            }
        }
        return result;
    }
    
    /**
     * Returns whether {@code prj} declares a variable named {@code varName}.
     * 
     * @param prj the project to inspect
     * @param varName the variable to look for
     * @return {@code true} for contained/declared, {@code false} else
     */
    public static boolean containsVariable(Project prj, String varName) {
        boolean result = false;
        try {
            result = ModelQuery.findVariable(prj, varName, null) != null;
        } catch (ModelQueryException e) {
            // result == false
        }
        return result;
    }

    /**
     * Returns whether {@code prj} represents an application template project.
     * 
     * @param prj the project to check
     * @return {@code true} for template, {@code false} else
     */
    public static boolean isTemplate(Project prj) {
        return prj.getName().startsWith("TemplatePart");
    }
    
    /**
     * Returns whether {@code var} represents an application template.
     * 
     * @param var the variable to check
     * @return {@code true} for template, {@code false} else
     */
    public static boolean isTemplate(AbstractVariable var) {
        return isApplication(var) && isInTemplate(var);
    }

    /**
     * Returns whether {@code var} represents an application.
     * 
     * @param var the variable to check
     * @return {@code true} for application, {@code false} else
     */
    public static boolean isApplication(AbstractVariable var) {
        return isOfCompoundType(var, "Application");
    }
        
    /**
     * Returns whether {@code var} is in a template.
     * 
     * @param var the variable to check
     * @return {@code true} if {@code var} is declared in a template, {@code false} else
     */
    public static boolean isInTemplate(AbstractVariable var) {
        return isTemplate(var.getProject());
    }

    /**
     * Returns whether {@code var} is in a template.
     * 
     * @param var the variable to check
     * @return {@code true} if {@code var} is declared in a template, {@code false} else
     */
    public static boolean isInTemplate(IDecisionVariable var) {
        boolean inTemplate = false;
        IConfigurationElement iter = var;
        while (!inTemplate && iter instanceof IDecisionVariable) {
            inTemplate = isTemplate(iter.getDeclaration().getProject());
            iter = iter.getParent();
        }
        return inTemplate;
    }

    /**
     * Returns the project the outermost variable is declared within.
     * 
     * @param var the variable to return the project for
     * @return the project or <b>null</b>
     */
    public static Project getProject(IDecisionVariable var) {
        IConfigurationElement iter = var;
        while (iter.getParent() instanceof IDecisionVariable) {
            iter = iter.getParent();
        }
        return null == iter ? null : iter.getDeclaration().getProject();
    }

    /**
     * Returns the projects that use {@code var}.
     * 
     * @param root the project to start looking into
     * @param var the variable to search for
     * @return the projects using {@code var}
     */
    public static Set<Project> findProjectsUsingVariable(Project root, AbstractVariable var) {
        Set<Project> usedIn = new HashSet<>();
        root.accept(new VariableInProjectFinder(root, var, usedIn));
        return usedIn;
    }
    
    /**
     * Finds a variable use in IVML projects.
     * 
     * @author Holger Eichelberger, SSE
     */
    private static class VariableInProjectFinder extends AbstractProjectVisitor {

        private VariableInConstraintFinder varFinder;
        private AbstractVariable toFind;
        private Set<Project> result;
        
        /**
         * Creates the finder.
         * 
         * @param originProject the project where the search started at
         * @param toFind the variable to find
         * @param result the set of projects using {@code var} to be modified as a side effect
         */
        protected VariableInProjectFinder(Project originProject, AbstractVariable toFind, Set<Project> result) {
            super(originProject, FilterType.ALL);
            this.toFind = toFind;
            this.result = result;
            varFinder = new VariableInConstraintFinder(toFind, result);
        }
        
        @Override
        public void visitDecisionVariableDeclaration(DecisionVariableDeclaration decl) {
            if (decl == toFind) {
                result.add(decl.getProject());
            }
            if (decl.getDefaultValue() != null) {
                decl.getDefaultValue().accept(varFinder);
            }
        }

        @Override
        public void visitAttribute(Attribute attribute) {
            if (attribute == toFind) {
                result.add(attribute.getProject());
            }
            if (attribute.getDefaultValue() != null) {
                attribute.getDefaultValue().accept(varFinder);
            }
        }

        @Override
        public void visitConstraint(Constraint constraint) {
            constraint.getConsSyntax().accept(varFinder);
        }

        @Override
        public void visitFreezeBlock(FreezeBlock freeze) {
            for (int f = 0; f < freeze.getFreezableCount(); f++) {
                freeze.getFreezable(f).accept(this);
            }
        }

        @Override
        public void visitOperationDefinition(OperationDefinition opdef) {
            opdef.getOperation().getFunction().accept(varFinder);
        }

        @Override
        public void visitPartialEvaluationBlock(PartialEvaluationBlock block) {
        }

        @Override
        public void visitProjectInterface(ProjectInterface iface) {
        }

        @Override
        public void visitComment(Comment comment) {
        }

        @Override
        public void visitAttributeAssignment(AttributeAssignment assignment) {
            for (int c = 0; c < assignment.getConstraintsCount(); c++) {
                assignment.getConstraint(c).accept(this);
            }
            for (int d = 0; d < assignment.getDeclarationCount(); d++) {
                assignment.getDeclaration(d).accept(this);
            }
        }

        @Override
        public void visitCompoundAccessStatement(CompoundAccessStatement access) {
            access.getCompoundVariable().accept(this);
        }

        @Override
        public void visitEnum(Enum eenum) {
        }

        @Override
        public void visitOrderedEnum(OrderedEnum eenum) {
        }

        @Override
        public void visitCompound(Compound compound) {
            for (int c = 0; c < compound.getConstraintsCount(); c++) {
                compound.getConstraint(c).accept(this);
            }
            for (int d = 0; d < compound.getDeclarationCount(); d++) {
                compound.getDeclaration(d).accept(this);
            }
        }

        @Override
        public void visitDerivedDatatype(DerivedDatatype datatype) {
            for (int c = 0; c < datatype.getConstraintCount(); c++) {
                datatype.getConstraint(c).accept(this);
            }
        }

        @Override
        public void visitEnumLiteral(EnumLiteral literal) {
        }

        @Override
        public void visitReference(Reference reference) {
        }

        @Override
        public void visitSequence(Sequence sequence) {
        }

        @Override
        public void visitSet(net.ssehub.easy.varModel.model.datatypes.Set set) {
        }
        
    }

    /**
     * Finds variables in IVML expressions. 
     * 
     * @author Holger Eichelberger, SSE
     */
    private static class VariableInConstraintFinder extends AbstractVariableInConstraintFinder {

        private AbstractVariable toFind;
        private Set<Project> result; 

        /**
         * Creates the finder.
         * 
         * @param toFind the variable to find
         * @param result the set of projects using {@code var} to be modified as a side effect
         */
        protected VariableInConstraintFinder(AbstractVariable toFind, Set<Project> result) {
            super(true);
            this.toFind = toFind;
            this.result = result;
        }

        @Override
        public void visitAnnotationVariable(AttributeVariable variable) {
            addVariable(variable.getVariable());
            if (null != variable.getQualifier()) {
                variable.getQualifier().accept(this);
            }
        }

        @Override
        public void visitLet(Let let) {
            let.getInitExpression().accept(this);
            let.getInExpression().accept(this);
        }

        @Override
        public void visitContainerOperationCall(ContainerOperationCall call) {
            call.getContainer().accept(this);
            call.getExpression().accept(this);
        }

        @Override
        public void visitCompoundAccess(CompoundAccess access) {
            addVariable(access.getResolvedSlot());
        }

        @Override
        protected void addVariable(AbstractVariable declaration) {
            if (declaration == toFind) {
                result.add(declaration.getProject());
            }
        }
        
    }
    
    /**
     * Collects all imports, i.e., the import hull starting with {@code prj}.
     * 
     * @param prj the project to start the imports with
     * @param projects the imported projects
     */
    public static void collectImports(Project prj, Set<Project> projects) {
        if (null != prj && !projects.contains(prj)) {
            projects.add(prj);
            for (int i = 0; i < prj.getImportsCount(); i++) {
                ProjectImport imp = prj.getImport(i);
                collectImports(imp.getResolved(), projects);
            }
        }
    }
    
    /**
     * Iterates through specified elements of {@code prj}.
     * 
     * @param <E> the type to select/iterate over
     * @param prj the project to take the elements from
     * @param cls representation of the type/filter
     * @param consumer called for each matching element
     */
    public static <E> void iterElements(Project prj, Class<E> cls, Consumer<E> consumer) {
        for (int e = 0; e < prj.getElementCount(); e++) {
            ContainableModelElement elt = prj.getElement(e);
            if (cls.isInstance(elt)) {
                consumer.accept(cls.cast(elt));
            }
        }
    }

    /**
     * Returns whether in {@code prj} an annotation with given {@code name} is declared/annotated.
     * 
     * @param prj the project
     * @param name the name of the annotation
     * @return {@code true} for exists, {@code false} else
     */
    public static boolean hasAnnotation(Project prj, String name) {
        boolean found = false;
        for (int e = 0; !found && e < prj.getElementCount(); e++) {
            ContainableModelElement elt = prj.getElement(e);
            if (elt instanceof Attribute) {
                Attribute attr = (Attribute) elt;
                found = attr.getName().equals(name);
            }
        }
        return found;
    }

    /**
     * Obtains (gets or creates) a decision from {@code cfg}.
     * 
     * @param cfg the configuration
     * @param decl the variable declaration to obtain the decision for
     * @return the decision
     * @throws ConfigurationException if obtaining the decision fails
     */
    public static IDecisionVariable obtainDecision(net.ssehub.easy.varModel.confModel.Configuration cfg, 
        AbstractVariable decl) throws ConfigurationException {
        IDecisionVariable result = cfg.getDecision(decl);
        if (null == result) {
            result = cfg.createDecision(decl);
        }
        return result;
    }
    
    /**
     * Returns the language to be used for {@link LangString}.
     * 
     * @return the language
     */
    public static String getLang() {
        return ModelInfo.getLocale().getLanguage();
    }
    
    /**
     * Returns the value of a variable.
     * 
     * @param var the variable
     * @return the value
     */
    public static Object getValue(IDecisionVariable var) {
        Object aasValue = null;
        if (null != var && null != var.getValue()) {
            ValueVisitor valueVisitor = new ValueVisitor();
            var.getValue().accept(valueVisitor);
            aasValue = valueVisitor.getAasValue();
        }
        return aasValue;
    }
    
    /**
     * Returns the string value of {@code var}. If the value is empty, return <b>null</b>.
     * 
     * @param var the variable to read the string value from
     * @return the string value or <b>null</b>
     */
    public static String getStringValueEmptyNull(IDecisionVariable var) {
        String result = null;
        Object val = getValue(var);
        if (null != val) {
            result = val.toString();
            if (result.length() == 0) {
                result = null;
            }
        }
        return result;
    }
    
    /**
     * Returns if {@code mVal} is a reference to a variable with a field name with value {@code name}.
     * 
     * @param name the name to look for
     * @param cfg the configuration to resolve the reference
     * @param mVal the value possibly containing a reference value
     * @return {@code true} if it is a reference with the desired property, {@code false} else
     */
    static boolean isRefWithName(String name, net.ssehub.easy.varModel.confModel.Configuration cfg, 
        Value mVal) {
        boolean result = false;
        if (mVal instanceof ReferenceValue) {
            ReferenceValue rVal = (ReferenceValue) mVal;
            IDecisionVariable var2 = cfg.getDecision(rVal.getValue());
            Object var2n = IvmlUtils.getValue(var2.getNestedElement("name"));
            String var2Name = null == var2n ? "" : var2n.toString();
            if (var2Name.equals(name)) {
                result = true;
            }
        }
        return result;
    }
    
    /**
     * Collects all declared services.
     * 
     * @param cfg the configuration to take the services from
     * @param serviceType the IVML data type used to select services
     * @return a mapping between service names and configured IVML variables
     */
    static ServiceMap collectServices(net.ssehub.easy.varModel.confModel.Configuration cfg, 
        IDatatype serviceType) {
        ServiceMap result = new ServiceMap();
        Iterator<IDecisionVariable> iter = cfg.iterator();
        while (iter.hasNext()) {
            IDecisionVariable cVar = iter.next();
            if (serviceType.isAssignableFrom(cVar.getDeclaration().getType())) {
                result.add(cVar);
            }
        }
        return result;
    }
    
    /**
     * Finds a service as IVML variable. 
     * 
     * @param services the mapped services
     * @param name the service name to search for
     * @return the service IVML variable, or <b>null</b> for not found
     */
    static AbstractVariable findServiceVar(ServiceMap services, String name) {
        AbstractVariable result = null;
        IDecisionVariable cVar = services.getService(name);
        if (null != cVar) {
            result = cVar.getDeclaration();
        }
        return result;
    }
 
    /**
     * Returns a value ignoring if {@code var} is null.
     * 
     * @param var the variable to return the value for
     * @return the value or <b>null</b>
     */
    public static Value getValueSafe(IDecisionVariable var) {
        return null == var ? null : var.getValue();
    }
    
    /**
     * Returns a nested value, returning <b>null</b> if {@code var} is null.
     * 
     * @param var the variable
     * @param nested the name of the nested variable
     * @return the value of the nested variable or <b>null</b>
     */
    public static Value getNestedValueSafe(IDecisionVariable var, String nested) {
        return getValueSafe(getNestedSafe(var, nested));
    }

    /**
     * Dereferences {@code value} if value is a reference value.
     * 
     * @param value the value to dereference
     * @return the dereferenced value or <b>null</b>
     */
    static AbstractVariable defererence(Value value) {
        AbstractVariable result = null;
        if (value instanceof ReferenceValue) {
            ReferenceValue rVal = (ReferenceValue) value;
            result = rVal.getValue();
        }
        return result;
    }
    
    /**
     * Iterates about the decision variable declarations directly contained in {@code prj}.
     * 
     * @param prj the project, no iteration if <b>null</b>
     * @param iter the iterator expression to be applied to all decision variable declarations
     * @throws ExecutionException if the iterator throws such an exception
     */
    static void iterVarDecls(Project prj, ExecutionConsumer<DecisionVariableDeclaration> iter) 
        throws ExecutionException {
        if (null != prj) {
            for (int e = 0; e < prj.getElementCount(); e++) {
                ContainableModelElement elt = prj.getElement(e);
                if (elt instanceof DecisionVariableDeclaration) {
                    iter.accept((DecisionVariableDeclaration) elt);
                }
            }
        }
    }
    
    /**
     * Removes elements from a (potential) IVML collection.
     * 
     * @param coll the value holding the collection, ignored if <b>null</b> or some other type of value
     * @param pred a predicate over the contained values indicating which values to delete
     * @return whether the collection is now empty, may be <b>null</b> if {@code coll} was no collection
     */
    static Boolean removeFromCollection(Value coll, Predicate<Value> pred) {
        Boolean isEmpty = null;
        if (coll instanceof ContainerValue) {
            ContainerValue cVal = (ContainerValue) coll;
            for (int n = cVal.getElementSize() - 1; n >= 0; n--) {
                Value eltVal = cVal.getElement(n);
                if (pred.test(eltVal)) {
                    cVal.removeElement(n);
                }
            }
            isEmpty = cVal.getElementSize() == 0;
        }
        return isEmpty;
    }
    
    /**
     * Returns the value of a slot.
     * @param value
     * @param slotName
     * @return
     */
    static Value getSlotValue(Value value, String slotName) {
        Value result = null;
        if (value instanceof CompoundValue) {
            result = ((CompoundValue) value).getNestedValue(slotName);
        }
        return result;
    }
    
    /**
     * Returns whether {@code val}, if it is a reference value, references a variable in {@code valid}.
     * 
     * @param val the value to be interpreted as reference, ignored if <b>null</b> or no value
     * @param valid the valid variable declarations, may be <b>null</b> leading to {@code false}
     * @return {@code true} if {@code val} is a reference and points to a variable in {@code valid}
     */
    static boolean isRefIn(Value val, Set<AbstractVariable> valid) {
        boolean result = false;
        // null == valid <-> !valid.contains -> false
        if (null != valid && val instanceof ReferenceValue) {
            result = valid.contains(((ReferenceValue) val).getValue());
        }
        return result;
    }

    /**
     * Returns the IVML variable that holds the implementation of {@code node}.
     * 
     * @param node the graph node
     * @param services the known services
     * @return the variable
     */
    static AbstractVariable getImplVar(IvmlGraphNode node, ServiceMap services) {
        AbstractVariable implVar = findServiceVar(services, node.getImpl()); // initial impl
        if (null == implVar && node.getVariable() != null) { // fallback
            implVar = node.getVariable().getDeclaration();
        }
        return implVar;
    }

    /**
     * Validates the name of a node and if there is none, sets a pseudo name based on {@code count}.
     * 
     * @param node the node to validate
     * @param count unique node counter per mesh
     * @return the name of {@code node}
     */
    static String validateName(IvmlGraphNode node, int count) {
        if (node.getName().length() == 0) { // just a fallback
            node.setName(String.valueOf(count));
        }
        return node.getName();
    }

    /**
     * Finds an existing IVML project in {@code scope} with given name or creates a new one with 
     * default freeze block.
     * 
     * @param scope the scope to look for
     * @param projectName the project name
     * @param find try to find the project or directly create a new project 
     * @return the project, created or found
     */
    static Project findOrCreateProject(Project scope, String projectName, boolean find) {
        return findOrCreateProject(scope, projectName, find, true);
    }

    /**
     * Finds an existing IVML project in {@code scope} with given name or creates a new one with 
     * default freeze block (if enabled).
     * 
     * @param scope the scope to look for
     * @param projectName the project name
     * @param find try to find the project or directly create a new project 
     * @param create if not found, create a project
     * @return the project, created or found
     */
    static Project findOrCreateProject(Project scope, String projectName, boolean find, boolean create) {
        Project result = find ? ModelQuery.findProject(scope, projectName) : null;
        if (null == result && create) {
            result = new Project(projectName);
            IFreezable[] freezables = new IFreezable[] {result};
            // TODO add condition
            FreezeBlock freeze = new FreezeBlock(freezables, null, null, result);
            result.add(freeze);
        }
        return result;
    }

}
